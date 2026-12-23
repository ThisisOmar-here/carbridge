# Privacy and permissions

CarBridge has no server, no account and no analytics. Readings are kept in memory and cleared when you tap **Stop all**.

| Permission | Why it is there |
| --- | --- |
| Location | Checks the speed reading against satellite position, and finds Bluetooth adapters on older Android. Positions are not stored or shared |
| Nearby devices, Bluetooth | Connects to an OBD adapter you choose |
| Internet, network state | Connects to a Wi-Fi OBD adapter. Only private addresses are accepted |
| See installed apps | Finds the factory car service, which has a different name on each screen |
| Read logs | Optional. Reads only the factory app's CAN messages. It works only if you grant it from a computer |
| Accessibility | Optional. Reads the factory app's energy, trip and tyre pages while they are open. It is limited to that app |
| Screen capture | Optional. Counts the colours of the arrows on the energy page. No image is saved |
| Start at boot | Optional. Off until you turn it on |

**What an approved app can see:** all current readings, including the car's make and model, speed, odometer and trouble codes when available. Approve only apps you trust. **API → Revoke all access** removes access for every app.

**Vehicle identification number:** if an OBD adapter reports one, CarBridge keeps only a short fingerprint of it, to recognise the car next time. The number itself is not shown or shared.

**Power menu:** any app on the screen can ask CarBridge to open Android's power menu while screen reading is on. It only opens the menu. You still choose what happens.
