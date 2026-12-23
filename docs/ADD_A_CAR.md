# Add your car or screen

You can do steps 1 to 3 without writing code. Stay parked the whole time, and leave the factory settings and wiring alone.

## 1. See what your screen offers

Install CarBridge, tap **Choose vehicle & listen**, and pick your car or **Enter another car**. Look at the **Sources** panel. Each line is one kind of head unit service, and says whether it was found.

Tap **What the head unit reports** in the vehicle menu to see the CAN box setting the factory app is using.

## 2. Find which row is which

Change one thing in the car and see what moves:

1. Open one door, wait, and close it. Note the row that changed and its values.
2. Repeat for each door, the trunk, the lights and reverse.
3. For controller or USB input, use **Compare a switch**. It takes three samples (off, on, off) and lists the bits that changed and came back.

The same door can be `1` for open on one screen and `2` on another. Write down both values.

## 3. Send a report

Open a [car report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose) with what you found. The [test list](VEHICLE_TEST.md) helps you cover everything. "Nothing showed up" is useful too.

## 4. Turn it into code

| To add | Edit |
| --- | --- |
| A car to the menu | `PRESETS` in `Car.java` |
| A common name for a reading you confirmed | `MAP` in `Unified.java` |
| A new head unit service | A new `...Link.java` that listens, plus a pure decoder that can be tested. `HcnLink.java` is a good example |
| An OBD formula | `Obd.java` |

Add a check in `tests/` with real input and the expected result, then run `./test.sh`.

## Known CAN box numbers

These are the numbers the Car Info app uses for the 2012 to 2017 Camry. They are menu entries, not CAN identifiers.

| Number | Box maker | Entry |
| --- | --- | --- |
| 1117 | Hiworld | 2012-2013 Camry |
| 1105 | Hiworld | 2012-2016 Camry |
| 13288 | Hiworld | 2012-Present Camry (North America) |
| 14385 | Hiworld | 2012-2017 Camry (ASEAN) |
