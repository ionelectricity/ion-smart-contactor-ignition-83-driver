# HANbreaker Ignition 8.3 OPC-UA Driver

This is a native device driver module for **Ignition 8.3** by Inductive Automation. It acts as an edge gateway driver bridging the iON Smart Contactor (ESP32-based REST API) directly into Ignition's internal OPC-UA Server.

This driver periodically polls the contactor for live telemetry, exposes OPC-UA Method calls to control physical relays, and features a background synchronization loop that pulls offline historical events from the device's flash memory into the Ignition Event Bus.

## 🚀 Supported Features

### 1. Real-Time Telemetry (Data Access)
Exposes live grid measurements directly into the Ignition OPC Browser (`HanbreakerDevice/ParameterSet/Line_X`):
*   Voltage (Vrms)
*   Current (Irms)
*   Active Power (W)
*   Frequency (Hz)
*   Relay State (Boolean)
*   Manual Mode Status (Boolean)

### 2. Remote Control (Method Calls)
Provides secure OPC-UA Methods (`HanbreakerDevice/MethodSet/`) to manipulate the contactor:
*   `SetRelayState(LineIndex, State)`: Turn a specific relay ON/OFF.
*   `SetAllRelaysState(State)`: Batch command to actuate all relays simultaneously.
*   `SetManualMode(LineIndex, State)`: Override local timetable schedules and take manual control via OPC-UA.

### 3. Event History Synchronization
*   **Custom Event Types:** Registers `PowerQualityEvent` and `HanbreakerSystemEvent` within the Ignition OPC-UA server.
*   **Store and Forward:** A background loop continuously polls the ESP32 for new log entries. If Ignition goes offline, it will automatically download the missing events when it reconnects and inject them into the Ignition Event Bus.

---

## 🛠️ For End-Users: How to Install

1. Download the latest `.modl` file from the [Releases](../../releases) page.
2. Log into your Ignition 8.3 Gateway Webpage.
3. Navigate to **Config** ➔ **System** ➔ **Modules**.
4. Click **Install or Upgrade a Module**, select the downloaded `.modl` file, and accept the certificate warning (if unsigned/developer mode).
5. Navigate to **Config** ➔ **OPC UA** ➔ **Device Connections**.
6. Click **Create New Device**, scroll down, and select **Hanbreaker Smart Contactor**.
7. Enter your Hanbreaker's IP address and hit **Save**.
8. Open the Ignition Designer. Your device will now appear in the OPC Browser!

---

## 👨‍💻 For Developers: How to Compile from Source

This module uses **Maven** to build the Ignition `.modl` file. It targets the Ignition 8.3 SDK (Java 17).

### Prerequisites
* [Java Development Kit (JDK) 17](https://adoptium.net/) or higher.
* [Apache Maven](https://maven.apache.org/) (Version 3.8+ recommended).
* (Optional) An IDE like IntelliJ IDEA or Eclipse.

### Compilation Steps

1. **Clone the repository:**
   ```bash
   git clone https://github.com/ionelectricity/ion-smart-contactor-ignition-83-driver.git
   cd ion-smart-contactor-ignition-83-driver
   ```

2. **Run the Maven Package Phase:**
   This will compile the Gateway Java source code and trigger the `ignition-maven-plugin` to assemble the final module.
   ```bash
   mvn clean package
   ```

3. **Locate the Module File:**
   If the build is successful, the `.modl` file will be generated in the `hanbreaker-device-build/target/` directory:
   ```bash
   ls hanbreaker-device-build/target/*.modl
   # Output: opc-ua-device-build-1.3.0-SNAPSHOT.modl
   ```

### Updating the Ignition SDK Version
If you need to update the driver to target a newer Ignition 8.3.x release, edit the root `pom.xml`:

```xml
<properties>
    <ignition-platform-version>8.3.4</ignition-platform-version>
    <!-- Update this version number -->
</properties>
```
*Note: Ignition modules are generally forwards-compatible within a major release version, but targeting the exact Gateway version you are deploying to is recommended.*

### Code Structure
*   **`HanbreakerDeviceConfig.java`**: Uses Java 17 `record` types and OpenAPI annotations to dynamically generate the Ignition Gateway configuration web interface.
*   **`HanbreakerDevice.java`**: The core driver. Implements Milo's `ManagedAddressSpaceWithLifecycle` to generate the OPC-UA Node tree, registers Method invocation handlers, and executes the async `HttpClient` polling loops.