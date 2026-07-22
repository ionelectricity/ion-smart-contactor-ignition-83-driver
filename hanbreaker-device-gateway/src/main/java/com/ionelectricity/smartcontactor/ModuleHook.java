package com.ionelectricity.smartcontactor;

import com.inductiveautomation.ignition.common.BundleUtil;
import com.inductiveautomation.ignition.common.licensing.LicenseState;
import com.inductiveautomation.ignition.gateway.model.GatewayContext;
import com.inductiveautomation.ignition.gateway.opcua.server.api.AbstractDeviceModuleHook;
import com.inductiveautomation.ignition.gateway.opcua.server.api.DeviceExtensionPoint;

import java.util.List;

public class ModuleHook extends AbstractDeviceModuleHook {

    @Override
    public void setup(GatewayContext context) {
        super.setup(context);
        // Register our properties file for UI localization
        BundleUtil.get().addBundle(HanbreakerDevice.class);
    }

    @Override
    public void startup(LicenseState activationState) {
        super.startup(activationState);
    }

    @Override
    public void shutdown() {
        super.shutdown();
        BundleUtil.get().removeBundle(HanbreakerDevice.class);
    }

    @Override
    protected List<DeviceExtensionPoint<?>> getDeviceExtensionPoints() {
        return List.of(new HanbreakerDeviceExtensionPoint());
    }
}