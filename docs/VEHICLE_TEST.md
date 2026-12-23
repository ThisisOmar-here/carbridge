# Testing CarBridge in a car

Use this list when you try CarBridge on a new car or screen. Paste the filled table into a [car report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose).

Record the head unit, Android version, car make, model, year, trim, powertrain, decoder brand, selected profile, OBD adapter and transport. Keep a separate copy of this checklist for each combination. No VIN or personal information is needed.

## Local Android API

- [ ] Install both APKs on the same Android device. Confirm the client cannot see readings before consent.
- [ ] In CarBridge Client, request access. Deny once, then request again and allow. Confirm two source statuses appear even without hardware.
- [ ] Open the standalone reader, start a source, return to the client and verify the statuses update. Test portrait and landscape where supported.
- [ ] Switch to another app and return. Verify collection continues. Check the notification stop control when notifications are enabled.
- [ ] In CarBridge, select API and revoke all access. Confirm the next client query cannot display vehicle readings. Grant again if needed.

## Vehicle data

Perform these checks while parked in a suitable location. Use a passenger or technician for any checks requiring vehicle movement.

- [ ] Verify the original factory car screen works first. If it fails, check the physical decoder and the selected vehicle profile before investigating the APK.
- [ ] Choose your vehicle and listen. Open and close one door at a time. Confirm the correct door changes in the dashboard and the client. Record any reversed flags or swapped sides.
- [ ] Compare displayed climate values against the original controls. Document unknown vendor scales. Ignore placeholder values.
- [ ] Connect the paired Bluetooth Classic or Wi-Fi adapter. Watch for advertised PIDs, then compare supported RPM, speed at rest and temperatures to a known-good scan tool on a separate session.
- [ ] Verify unavailable readings remain absent or null. Confirm a real zero is distinguishable from a missing reading.
- [ ] Disconnect the adapter while parked. Confirm the status changes and old OBD values clear. Reconnect and select the source again.
- [ ] Select Stop all. Confirm only status rows remain. Record which keys and units have been validated.

| Source and key | Reference | Observed | Unit | Result and notes |
| --- | --- | --- | --- | --- |
| jancar / door.front_left | | | boolean | |
| jancar / climate.left_temp | | | vendor | |
| obd / rpm | | | rpm | |
| obd / speed | | | km/h | |
| obd / coolant_temp | | | °C | |
