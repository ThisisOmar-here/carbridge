# CarBridge API

## Stable Android endpoints

| Purpose | Value |
| --- | --- |
| Reader package | `dev.car.bridge` |
| Dashboard | `dev.car.bridge.Main` |
| User consent activity | `dev.car.bridge.Grant` |
| Snapshot URI | `content://dev.car.bridge/v1/sensors` |
| MIME type | `vnd.android.cursor.dir/vnd.dev.car.bridge.sensor` |
| Private foreground service | `dev.car.bridge.Reader` |
| Sample app | `dev.car.sample` |
| Sample activity | `dev.car.sample.Client` |

The provider is private and grants individual apps read access to this one URI, with user consent. It exposes the latest snapshot. No network API, arbitrary diagnostic command, write method or remote start is provided. The client must be on the same Android user profile. Querying does not start vehicle polling. To let the user start it, open the dashboard.

### Integration in another Android app

Add this package query directly inside your manifest element.

```xml
<queries>
    <package android:name="dev.car.bridge"/>
</queries>
```

In a Kotlin activity that uses the AndroidX activity result API, register the result handler as a property. Call requestReadings from a user action. Handle a missing CarBridge installation and access denial in your UI.

```kotlin
private val readings = android.net.Uri.parse("content://dev.car.bridge/v1/sensors")
private val ask = registerForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
) { result ->
    if (result.resultCode == RESULT_OK && result.data?.data == readings) {
        contentResolver.takePersistableUriPermission(
            readings, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
    }
}
fun requestReadings() {
    ask.launch(android.content.Intent().setClassName("dev.car.bridge", "dev.car.bridge.Grant"))
}
```

On an IO dispatcher or worker thread, request a snapshot about once a second while the consuming screen is visible. A client can read less often. The example enforces its own five-second freshness limit. A missing value must stay missing.

```kotlin
fun readRpm(): Double? {
    try {
        contentResolver.query(readings, null, null, null, null)?.use { c ->
            fun col(name: String) = c.getColumnIndexOrThrow(name)
            while (c.moveToNext()) {
                if (c.getString(col("source")) == "obd" &&
                    c.getString(col("key")) == "rpm" &&
                    c.getString(col("state")) == "ok" &&
                    c.getLong(col("age_ms")) <= 5000 &&
                    !c.isNull(col("value"))) return c.getDouble(col("value"))
            }
        }
    } catch (denied: SecurityException) {
        // Offer the permission screen again after the user requests it.
    }
    return null
}
```

The Java sample in `client/src/Client.java` needs only the Android framework. Android handles permission persistence and revocation. The provider accepts an unfiltered query. Filter the result by source and key in your app. To be told about changes, register a `ContentObserver` on the same URI. Doors, reverse, ignition and gear also notify `content://dev.car.bridge/v1/sensors/urgent` straight away.

## Snapshot contract

| Column | Meaning |
| --- | --- |
| source | Where the reading came from: `hcn`, `screen`, `jancar`, `icar`, `twinfo`, `mcu`, `fyt`, `obd` and others. `car` holds one common name for each reading, whichever source supplied it. |
| key | Stable name within that source. `_status` is a human-readable source status. |
| value | Number, text or null. Booleans use integer 0 and 1. For raw data this is hexadecimal text. |
| unit | Engineering unit, boolean, code, vendor or hex. Vendor scales and enum meanings can vary by vehicle. |
| sample_ms | Unix time in milliseconds when the reader received the update or recorded the query result. Null for status. |
| age_ms | Monotonic time since that update. Null for status. |
| state | See below. |
| pid | OBD request in hexadecimal, or the original source and key for `car` rows, or the vendor field the value came from. |
| ecu | Address of the control unit that answered an OBD request, or null. |
| raw_hex | First matching OBD response data after the 41 and PID bytes, or null. |

| State | Interpretation |
| --- | --- |
| ok | Decoded OBD value or a JanCar boolean. |
| vendor | Original value from the head unit, meaning not confirmed. Verify scale, direction, ranges and sentinel values before conversion. |
| raw | Advertised PID with a payload and no implemented conversion. Its key is `pid_XX`. |
| pending | Advertised PID awaiting its first poll. |
| unavailable | Missing response, absent value or insufficient data. |
| stale | Last non-null observation is older than 30 seconds. Event-driven states may stay unchanged for longer. |
| status | Informational source state. Do not parse the English message as a protocol. |

Rows are keyed by the pair (source, key). Do not equate `jancar/trip.instant_speed` with `obd/speed` until vehicle-specific units have been checked. Some JanCar callbacks contain whole structures with default or placeholder values. A received field does not prove a physical sensor is present. JanCar fields appear after events. Missing OBD fields may be unsupported or undiscovered.

OBD discovery follows the Mode 01 support bitmaps from PID 00 through E0 as advertised. The reader merges support masks across responders and uses the first matching data response for each request. It does not identify separate ECUs. It prioritizes RPM and speed, interleaves up to five other PIDs, and pauses 80 ms between requests. Adapter response times control the actual rate. The app resets the ELM session with ATZ, configures echo, line feeds, headers and automatic protocol selection, and requests current data only. Use one diagnostic client per adapter. Reader settings do not select the vehicle profile.

## Head unit interfaces

CarBridge looks for several car services and listens to the ones that exist. It never writes to them.

| Family | How CarBridge finds it | What it reads | Code |
| --- | --- | --- | --- |
| HCN Car Info | App `com.hcn.autocan` | Ignition, reverse and outside temperature broadcasts, door properties, two system settings | `HcnLink.java` |
| Car Info screens | The same app, through Android accessibility | Energy, trip and tyre pages while they are open | `CarInfoScreen.java`, `ScreenColors.java`, `ScreenFlow.java` |
| JanCar | Component `com.can.activity/com.can.ui.CanPopWind`, action `com.jancar.canservice` | Service callbacks 1 to 14 | `JanLink.java`, `JanFrames.java` |
| ICar | Service `com.jancar.services.car.ICar` | Car state getters and events | `IcarLink.java`, `UnitFrames.java` |
| TW car info | Service `com.tw.carinfoservice` | Headlight flag and callbacks | `TwInfoLink.java`, `UnitFrames.java` |
| TW MCU bus | System class `android.tw.john.TWUtil` | Controller messages | `McuLink.java` |
| FYT / SYU | App `com.syu.ms` | Module updates | `FytLink.java` |
| OBD-II | ELM327 adapter over Bluetooth Classic or Wi-Fi | Standard Mode 01 data | `ObdLink.java`, `Elm.java`, `Obd.java` |

Two rules keep this safe. Never ask the factory app for its serial port (`com.hcn.request.serialport`), because it can cut off the CAN box. Never call the send codes of a vendor service.

## Extending coverage

| File under src/dev/car/bridge | Responsibility |
| --- | --- |
| Main.java, Reader.java | Responsive dashboard, foreground lifecycle and stop controls |
| JanLink.java, JanFrames.java | JanCar subscription and callback field layouts |
| ObdLink.java, Elm.java | Bluetooth Classic, Wi-Fi, request restrictions and polling |
| Obd.java | Support masks, OBD payload parsing, units and conversions |
| Sensors.java, Grant.java | Snapshot, age, access and read-only API |

Add a verified OBD formula in Obd.java, add known inputs and outputs to tests/Checks.java, run the tests to rebuild `docs/SENSORS.csv`, then build. For a different JanCar version, confirm the service component, Binder descriptors, transaction numbers and field order first. For other head-unit brands, add a separate documented data source. Preserve the existing key meanings and version the URI for breaking changes.
