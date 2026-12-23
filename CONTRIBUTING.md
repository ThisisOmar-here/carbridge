# Contributing to CarBridge

Thank you for helping. CarBridge gets better mostly through people trying it in different cars, so reports are as welcome as code.

## Ways to help

| You have | You can |
| --- | --- |
| A car with an Android screen | [Send a car report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose) |
| A screen from another maker | Add its interface. See [Add your car](docs/ADD_A_CAR.md) |
| Another language | Translate. The app's text is still inside the Java files, so moving it to `res/values/strings.xml` comes first |
| Time to debug | Fix speed or hybrid flow on the 2013 Camry Hybrid |

## Before you share anything

Car screens hold personal data. Please:

- Crop out the date, phone names, maps, songs and contacts from photos
- Never post a VIN, a plate, a full settings dump or your location
- Never attach APKs or code from the factory apps. They belong to their makers. Describe what you observed instead

## Making a change

1. Fork the repo and create a branch.
2. Make the change. Keep one topic per pull request.
3. Run `./test.sh`, or `.\test.ps1` on Windows. Add a check for anything you decode.
4. Open a pull request. Say which car and screen you tested on, or write "not tested in a car". Both are fine.

## Rules that do not change

- **Listen only.** No commands to the car, the CAN box or a factory service.
- **Unknown stays unknown.** A missing reading is never shown as zero, off or closed.
- **Unconfirmed values are marked.** Use the state `vendor` until someone has compared the value with the car.
- **No network.** Readings do not leave the device.

By contributing you agree that your work is shared under the [Apache 2.0 licence](LICENSE).
