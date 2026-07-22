package com.ionelectricity.smartcontactor;

import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.DefaultValue;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.Description;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.FormCategory;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.FormField;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.Label;
import com.inductiveautomation.ignition.gateway.dataroutes.openapi.annotations.Required;
import com.inductiveautomation.ignition.gateway.web.nav.FormFieldType;

public record HanbreakerDeviceConfig(General general) {

    public record General(
        @FormCategory("GENERAL")
        @Label("Device IP Address")
        @FormField(FormFieldType.TEXT)
        @Required
        @Description("The IP address or hostname of the Hanbreaker relay (e.g. 192.168.1.50).")
        String ipAddress,

        @FormCategory("GENERAL")
        @Label("Polling Rate (ms)")
        @FormField(FormFieldType.NUMBER)
        @DefaultValue("3000")
        @Required
        @Description("How often to poll the device for telemetry (minimum 1000ms).")
        int pollRateMs
    ) {}
}