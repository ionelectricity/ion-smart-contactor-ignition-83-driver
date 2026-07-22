package com.ionelectricity.smartcontactor;

import com.inductiveautomation.ignition.gateway.config.ValidationErrors.Builder;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.SchemaUtil;
import com.inductiveautomation.ignition.gateway.opcua.server.api.Device;
import com.inductiveautomation.ignition.gateway.opcua.server.api.DeviceContext;
import com.inductiveautomation.ignition.gateway.opcua.server.api.DeviceExtensionPoint;
import com.inductiveautomation.ignition.gateway.opcua.server.api.DeviceProfileConfig;
import com.inductiveautomation.ignition.gateway.web.nav.ExtensionPointResourceForm;
import com.inductiveautomation.ignition.gateway.web.nav.WebUiComponent;
import java.util.Optional;
import java.util.Set;

public class HanbreakerDeviceExtensionPoint extends DeviceExtensionPoint<HanbreakerDeviceConfig> {

    public static final String TYPE_ID = "pt.semitronica.hanbreaker";

    public HanbreakerDeviceExtensionPoint() {
        super(
            TYPE_ID,
            "HanbreakerDevice.Meta.DisplayName",
            "HanbreakerDevice.Meta.Description",
            HanbreakerDeviceConfig.class
        );
    }

    @Override
    protected Device createDevice(
            DeviceContext context, DeviceProfileConfig profileConfig, HanbreakerDeviceConfig deviceConfig) {
        return new HanbreakerDevice(context, deviceConfig);
    }

    @Override
    public Optional<WebUiComponent> getWebUiComponent(ComponentType type) {
        return Optional.of(
            new ExtensionPointResourceForm(
                DeviceExtensionPoint.DEVICE_RESOURCE_TYPE,
                "Device Connection",
                TYPE_ID,
                SchemaUtil.fromType(DeviceProfileConfig.class),
                SchemaUtil.fromType(HanbreakerDeviceConfig.class),
                Set.of()
            )
        );
    }

    @Override
    protected void validate(HanbreakerDeviceConfig config, Builder errors) {
        errors.check(config.general().pollRateMs() >= 1000, "Polling Rate must be at least 1000 ms.");
        errors.check(config.general().ipAddress() != null && !config.general().ipAddress().isBlank(), "IP Address is required.");
    }
}