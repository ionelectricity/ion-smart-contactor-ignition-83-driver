package com.ionelectricity.smartcontactor;

import com.inductiveautomation.ignition.gateway.opcua.server.api.Device;
import com.inductiveautomation.ignition.gateway.opcua.server.api.DeviceContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.eclipse.milo.opcua.sdk.core.AccessLevel;
import org.eclipse.milo.opcua.sdk.core.Reference;
import org.eclipse.milo.opcua.sdk.server.ManagedAddressSpaceWithLifecycle;
import org.eclipse.milo.opcua.sdk.server.items.DataItem;
import org.eclipse.milo.opcua.sdk.server.items.MonitoredItem;
import org.eclipse.milo.opcua.sdk.server.nodes.UaFolderNode;
import org.eclipse.milo.opcua.sdk.server.nodes.UaVariableNode;
import org.eclipse.milo.opcua.sdk.server.nodes.filters.AttributeFilters;
import org.eclipse.milo.opcua.sdk.server.util.SubscriptionModel;
import org.eclipse.milo.opcua.stack.core.AttributeId;
import org.eclipse.milo.opcua.stack.core.NodeIds;
import org.eclipse.milo.opcua.stack.core.OpcUaDataType;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;

public class HanbreakerDevice extends ManagedAddressSpaceWithLifecycle implements Device {

    private final Logger logger = LoggerFactory.getLogger(getClass());

    private final SubscriptionModel subscriptionModel;
    private final DeviceContext context;
    private final HanbreakerDeviceConfig config;
    private final HttpClient httpClient;
    
    private final Map<String, UaVariableNode> liveNodes = new ConcurrentHashMap<>();
    private UaFolderNode rootNode;

    // Event Sync State Trackers
    private long lastPqiIndex = -1;
    private long lastSysIndex = -1;

    public HanbreakerDevice(DeviceContext context, HanbreakerDeviceConfig config) {
        super(context.getServer());
        this.context = context;
        this.config = config;
        this.subscriptionModel = new SubscriptionModel(context.getServer(), this);
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

        getLifecycleManager().addLifecycle(subscriptionModel);
        getLifecycleManager().addStartupTask(this::onStartup);
        getLifecycleManager().addShutdownTask(this::onShutdown);
    }

    @Override
    public String getStatus() {
        return "Running";
    }

    private void onStartup() {
        buildAddressSpace();

        // 1. Register Fast Telemetry Loop (Configured ms)
        context.getGatewayContext().getExecutionManager().registerAtFixedRate(
                HanbreakerDeviceExtensionPoint.TYPE_ID,
                context.getName() + "_Telemetry",
                this::pollTelemetry,
                config.general().pollRateMs(),
                TimeUnit.MILLISECONDS
        );

        // 2. Register Slow Event Sync Loop (10s)
        context.getGatewayContext().getExecutionManager().registerAtFixedRate(
                HanbreakerDeviceExtensionPoint.TYPE_ID,
                context.getName() + "_Events",
                this::pollEvents,
                10,
                TimeUnit.SECONDS
        );

        onDataItemsCreated(context.getSubscriptionModel().getDataItems(context.getName()));
    }

    private void onShutdown() {
        context.getSubscriptionModel().getDataItems(context.getName())
                .forEach(item -> item.setQuality(new StatusCode(StatusCodes.Uncertain_LastUsableValue)));

        context.getGatewayContext().getExecutionManager().unRegister(HanbreakerDeviceExtensionPoint.TYPE_ID, context.getName() + "_Telemetry");
        context.getGatewayContext().getExecutionManager().unRegister(HanbreakerDeviceExtensionPoint.TYPE_ID, context.getName() + "_Events");
    }

    private void buildAddressSpace() {
        // Device Root
        rootNode = new UaFolderNode(
                getNodeContext(),
                context.nodeId(context.getName()),
                context.qualifiedName(String.format("[%s]", context.getName())),
                new LocalizedText(String.format("[%s]", context.getName()))
        );
        getNodeManager().addNode(rootNode);
        rootNode.addReference(new Reference(
                rootNode.getNodeId(), NodeIds.Organizes, context.getRootNodeId().expanded(), Reference.Direction.INVERSE
        ));

        UaFolderNode parameterSet = addFolder(rootNode, "ParameterSet");
        UaFolderNode eventsFolder = addFolder(rootNode, "Events");

        // Telemetry Lines
        for (int i = 1; i <= 4; i++) {
            UaFolderNode lineFolder = addFolder(parameterSet, "Line_" + i);
            String pathPrefix = "ParameterSet/Line_" + i + "/";

            addAnalogItem(lineFolder, pathPrefix, "Voltage", OpcUaDataType.Float, false);
            addAnalogItem(lineFolder, pathPrefix, "Current", OpcUaDataType.Float, false);
            addAnalogItem(lineFolder, pathPrefix, "ActivePower", OpcUaDataType.Float, false);
            addAnalogItem(lineFolder, pathPrefix, "Frequency", OpcUaDataType.Float, false);
            
            // Relays are READ_WRITE
            addAnalogItem(lineFolder, pathPrefix, "RelayState", OpcUaDataType.Boolean, true);
            addAnalogItem(lineFolder, pathPrefix, "ManualMode", OpcUaDataType.Boolean, true);
        }

        // Event Tags
        addAnalogItem(eventsFolder, "Events/", "LastPQI_Data", OpcUaDataType.String, false);
        addAnalogItem(eventsFolder, "Events/", "LastPQI_Index", OpcUaDataType.Int32, false);
        addAnalogItem(eventsFolder, "Events/", "LastSystem_Data", OpcUaDataType.String, false);
        addAnalogItem(eventsFolder, "Events/", "LastSystem_Index", OpcUaDataType.Int32, false);
    }

    private UaFolderNode addFolder(UaFolderNode parent, String name) {
        String nodeIdStr = parent.getNodeId().getIdentifier().toString() + "/" + name;
        if (parent == rootNode) nodeIdStr = name;

        UaFolderNode folder = new UaFolderNode(
                getNodeContext(), context.nodeId(nodeIdStr), context.qualifiedName(name), new LocalizedText(name)
        );
        getNodeManager().addNode(folder);
        parent.addOrganizes(folder);
        return folder;
    }

    private void addAnalogItem(UaFolderNode parentFolder, String pathPrefix, String tagName, OpcUaDataType dataType, boolean writable) {
        String nodeIdStr = pathPrefix + tagName;
        
        // FIX: In Milo 1.x, AccessLevel is a Set
        Set<AccessLevel> access = writable ? AccessLevel.READ_WRITE : AccessLevel.READ_ONLY;

        UaVariableNode node = UaVariableNode.build(getNodeContext(), b ->
                b.setNodeId(context.nodeId(nodeIdStr))
                        .setBrowseName(context.qualifiedName(tagName))
                        .setDisplayName(new LocalizedText(tagName))
                        .setDataType(dataType.getNodeId())
                        .setTypeDefinition(NodeIds.BaseDataVariableType)
                        .setAccessLevel(access)
                        .setUserAccessLevel(access)
                        .build()
        );

        node.setValue(new DataValue(Variant.NULL_VALUE, new StatusCode(StatusCodes.Bad_WaitingForInitialData)));

        // Intercept writes for Controls (RelayState / ManualMode)
        if (writable) {
            node.getFilterChain().addLast(AttributeFilters.setValue((ctx, value) -> {
                boolean targetState = (Boolean) value.getValue().getValue();
                boolean success = handleControlWrite(nodeIdStr, targetState);
                if (success) {
                    ctx.setAttribute(AttributeId.Value, value);
                } else {
                    logger.warn("Failed to write command to Hanbreaker");
                }
            }));
        }

        getNodeManager().addNode(node);
        parentFolder.addOrganizes(node);
        liveNodes.put(nodeIdStr, node); 
    }

    // ================== CONTROL WRITES ==================

    private boolean handleControlWrite(String nodeIdStr, boolean targetState) {
        try {
            // Parses "ParameterSet/Line_1/RelayState"
            String[] parts = nodeIdStr.split("/");
            String lineStr = parts[1];
            String metric = parts[2];
            int lineIdx = Integer.parseInt(lineStr.split("_")[1]) - 1; // 0 to 3

            int[] arr = {255, 255, 255, 255};
            String endpoint = "";
            JsonObject payload = new JsonObject();
            JsonArray jsonArray = new JsonArray();

            if (metric.equals("RelayState")) {
                arr = new int[]{0, 0, 0, 0};
                arr[lineIdx] = 1;
                for (int val : arr) jsonArray.add(val);
                payload.add(targetState ? "setRelay" : "resetRelay", jsonArray);
                endpoint = "/api/relayComand";
            } else if (metric.equals("ManualMode")) {
                arr[lineIdx] = targetState ? 1 : 0;
                for (int val : arr) jsonArray.add(val);
                payload.add("relayMode", jsonArray);
                endpoint = "/api/enableRelayComand";
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + config.general().ipAddress() + endpoint))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;

        } catch (Exception e) {
            logger.error("Error sending control write to ESP32: {}", e.getMessage());
            return false;
        }
    }

    // ================== TELEMETRY LOOP ==================

    private void pollTelemetry() {
        String ip = config.general().ipAddress();
        if (ip == null || ip.isBlank()) return;

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + ip + "/api/readInfo"))
                    .timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"page\": \"pageMData\"}"))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
                JsonArray manualStates = root.has("_meta") && root.getAsJsonObject("_meta").has("relayManualState") ?
                        root.getAsJsonObject("_meta").getAsJsonArray("relayManualState") : null;

                if (root.has("m_data")) {
                    JsonArray mData = root.getAsJsonArray("m_data");
                    for (int i = 0; i < Math.min(4, mData.size()); i++) {
                        JsonObject line = mData.get(i).getAsJsonObject();
                        String prefix = "ParameterSet/Line_" + (i + 1);

                        updateNode(prefix + "/Voltage", line.has("vrms") ? line.get("vrms").getAsFloat() / 100.0f : 0f);
                        updateNode(prefix + "/Current", line.has("irms") ? line.get("irms").getAsFloat() / 1000.0f : 0f);
                        updateNode(prefix + "/ActivePower", line.has("pactive") ? line.get("pactive").getAsFloat() : 0f);
                        updateNode(prefix + "/Frequency", line.has("freq") ? line.get("freq").getAsFloat() / 1000.0f : 0f);
                        updateNode(prefix + "/RelayState", line.has("relay") && ((line.get("relay").getAsInt() & 1) == 1));
                        updateNode(prefix + "/ManualMode", manualStates != null && manualStates.size() > i && manualStates.get(i).getAsInt() == 1);
                    }
                }
            } else {
                setAllNodesQuality(StatusCodes.Bad_DeviceFailure);
            }
        } catch (Exception e) {
            setAllNodesQuality(StatusCodes.Bad_CommunicationError);
        }
    }

    private void updateNode(String nodeIdStr, Object value) {
        UaVariableNode node = liveNodes.get(nodeIdStr);
        if (node != null) {
            node.setValue(new DataValue(new Variant(value), StatusCode.GOOD));
        }
    }

    private void setAllNodesQuality(long statusCode) {
        DataValue badValue = new DataValue(Variant.NULL_VALUE, new StatusCode(statusCode));
        for (UaVariableNode node : liveNodes.values()) {
            // Keep Events tags alive even if telemetry drops
            if (!node.getNodeId().getIdentifier().toString().contains("Events/")) {
                node.setValue(badValue);
            }
        }
    }

    // ================== EVENT SYNC LOOP ==================

    private void pollEvents() {
        String ip = config.general().ipAddress();
        if (ip == null || ip.isBlank()) return;

        try {
            HttpRequest req = HttpRequest.newBuilder().uri(URI.create("http://" + ip + "/api/readInfo"))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"page\": \"pageInfo\"}")).build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return;

            JsonObject info = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!info.has("index")) return;
            JsonArray indices = info.getAsJsonArray("index");

            long currPqiIdx = indices.get(6).getAsLong();
            long currSysIdx = indices.get(7).getAsLong();

            // Initialize on first boot to prevent fetching thousands of old records
            if (lastPqiIndex == -1) {
                lastPqiIndex = currPqiIdx;
                updateNode("Events/LastPQI_Index", (int) lastPqiIndex);
            }
            if (lastSysIndex == -1) {
                lastSysIndex = currSysIdx;
                updateNode("Events/LastSystem_Index", (int) lastSysIndex);
            }

            // Sync PQI Events
            while (lastPqiIndex < currPqiIdx) {
                JsonObject pqi = fetchFileRecord("EVEPQI", lastPqiIndex);
                if (pqi != null && pqi.has("logevepqi")) {
                    updateNode("Events/LastPQI_Data", pqi.getAsJsonObject("logevepqi").toString());
                }
                lastPqiIndex++;
                updateNode("Events/LastPQI_Index", (int) lastPqiIndex);
            }

            // Sync System Events
            while (lastSysIndex < currSysIdx) {
                JsonObject sys = fetchFileRecord("EVENTS", lastSysIndex);
                if (sys != null && sys.has("logevents")) {
                    updateNode("Events/LastSystem_Data", sys.getAsJsonObject("logevents").toString());
                }
                lastSysIndex++;
                updateNode("Events/LastSystem_Index", (int) lastSysIndex);
            }

        } catch (Exception e) {
            logger.debug("Event sync error: {}", e.getMessage());
        }
    }

    private JsonObject fetchFileRecord(String fn, long index) throws Exception {
        String payload = String.format("{\"fn\": \"%s\", \"index\": %d}", fn, index);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://" + config.general().ipAddress() + "/api/readFile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() == 200) return JsonParser.parseString(res.body()).getAsJsonObject();
        return null;
    }

    // --- SubscriptionModel Delegation ---
    @Override public void onDataItemsCreated(List<DataItem> items) { subscriptionModel.onDataItemsCreated(items); }
    @Override public void onDataItemsModified(List<DataItem> items) { subscriptionModel.onDataItemsModified(items); }
    @Override public void onDataItemsDeleted(List<DataItem> items) { subscriptionModel.onDataItemsDeleted(items); }
    @Override public void onMonitoringModeChanged(List<MonitoredItem> items) { subscriptionModel.onMonitoringModeChanged(items); }
}