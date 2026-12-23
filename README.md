<p align="center"><img src="docs/images/logo.svg" width="96" alt="CarBridge logo"></p>

<h1 align="center">CarBridge</h1>

<p align="center"><b>Get your car's readings from the Android screen you already have.</b><br>
No root, no USB debugging, no OBD adapter.</p>

<p align="center">
  <a href="https://github.com/ThisisOmar-here/carbridge/actions/workflows/checks.yml"><img src="https://github.com/ThisisOmar-here/carbridge/actions/workflows/checks.yml/badge.svg" alt="Checks"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/status-early-f0883e" alt="Status: early">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="License: Apache 2.0"></a>
  <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-0b8f73" alt="Pull requests welcome"></a>
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> ·
  <a href="#what-works-today">What works</a> ·
  <a href="#use-it-in-your-app">Use it in your app</a> ·
  <a href="#add-your-car">Add your car</a> ·
  <a href="#questions-people-ask">Questions</a> ·
  <a href="docs/API.md">API</a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.svg">
    <img src="docs/images/hero-light.svg" alt="A car door opens. The CAN box tells the factory car app, CarBridge picks up the change, and an app you allow shows the door as open." width="100%">
  </picture>
  <br>
  <sub>A door opens, the factory app hears it, CarBridge passes it on. Illustration, not a screenshot.</sub>
</p>

<table align="center">
  <tr>
    <td align="center" width="25%"><h3>0</h3>cables, dongles<br>or root needed</td>
    <td align="center" width="25%"><h3>4</h3>kinds of reading<br>working in a real car</td>
    <td align="center" width="25%"><h3>0</h3>accounts, servers<br>or trackers</td>
    <td align="center" width="25%"><h3>1</h3>car tested so far.<br><a href="#add-your-car">Is yours next?</a></td>
  </tr>
</table>

Your aftermarket Android screen came with an app that shows your doors, lights and temperature. That app already has the data. CarBridge listens to it, and shares the readings with any app you allow.

## Quick start

| You have | Do this |
| --- | --- |
| **A car with an Android screen** | Build the APK below, install it, and open a door. |
| **An app that needs car data** | Jump to [Use it in your app](#use-it-in-your-app). About ten lines of code. |
| **A car or screen that isn't listed** | [Add your car](#add-your-car). The first steps need no code. |

**1. Build it.** You need JDK 17 or newer, and the Android SDK with platform 35 and build tools 35.0.0. No Gradle.

```bash
git clone https://github.com/ThisisOmar-here/carbridge.git
cd carbridge
export ANDROID_HOME=~/Android/Sdk   # where your SDK is
./build.sh                          # APKs land in build/
```

On Windows, run `.\build.ps1` in PowerShell 7. The APKs land in the project folder.

**2. Install it.** Copy `CarBridge.apk` to the screen on a USB stick and open it there.

**3. Open a door.** While parked, tap **Choose vehicle & listen**, then open and close a door. Its row changes in the list.

Nothing moved? That is worth [a report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose) too.

## How it works

The CAN box behind your screen speaks only to the factory car app. But that app leaves traces other apps can see:

| Trace | What it tells you |
| --- | --- |
| **Broadcasts** | Ignition, reverse gear and outside temperature, as they change |
| **System properties and settings** | The state of each door |
| **Its own screens** | Energy flow, fuel range and tyre pressure, read through Android's accessibility service while they are open |

CarBridge collects them in one place, says where each reading came from, and marks the ones nobody has confirmed yet.

**It only listens. It never sends a command to the car, the CAN box or the factory app.**

## What works today

Tested in one car: a **2013 Toyota Camry Hybrid** with a Hiworld CAN box and the Car Info app.

| Reading | In the car | Good to know |
| --- | --- | --- |
| **Doors and trunk** | ✅ Works | Raw value for each door. Which number means open differs between screens |
| **Reverse gear** | ✅ Works | |
| **Lights** | ✅ Works | |
| **Outside temperature** | ✅ Works | |
| **Speed** | ❌ Wrong | Don't use it yet. [Help wanted](CONTRIBUTING.md) |
| **Hybrid energy flow** | ❌ Wrong | Don't use it yet. [Help wanted](CONTRIBUTING.md) |
| **Fuel range, tyre pressure** | ❔ Not tested | |
| **OBD-II, 108 readings** | ❔ Not tested | Optional. Needs an ELM327 adapter |

Head units come in families, and each one shares data its own way. CarBridge has code for these:

| Head unit family | Status |
| --- | --- |
| **HCN**, with the Car Info app | ✅ Tested in one car |
| **JanCar** and **ICar** | ❔ Needs a tester |
| **FYT / SYU** | ❔ Needs a tester |
| **TW** | ❔ Needs a tester |

## Use it in your app

Any app on the same screen can read the values, once you say yes to it.

```java
Uri readings = Uri.parse("content://dev.car.bridge/v1/sensors");

// Ask once. The user sees who is asking and can say no.
startActivityForResult(
    new Intent().setClassName("dev.car.bridge", "dev.car.bridge.Grant"), 1);

// After they allow it, read off the main thread.
try (Cursor c = getContentResolver().query(readings, null, null, null, null)) {
    while (c != null && c.moveToNext()) {
        String key   = c.getString(c.getColumnIndexOrThrow("key"));
        String value = c.getString(c.getColumnIndexOrThrow("value"));
        String state = c.getString(c.getColumnIndexOrThrow("state"));  // ok, vendor, stale...
    }
}
```

- **Copy a working app.** [`client/`](client/src/Client.java) is a complete one in a single file.
- **Get told about changes.** Doors, reverse, ignition and gear have a fast lane. See the [API guide](docs/API.md).
- **Trust the state, not only the value.** `vendor` means nobody has confirmed what the number means.

## Add your car

CarBridge knows one car well. Every report makes it work for more people, and you don't need to write code to send one.

1. **Look.** Install it, start listening, and read the **Sources** panel. It says which services your screen has.
2. **Change one thing.** Open one door, then close it. Note which row moved and both values.
3. **Tell us.** [Send a car report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose). "Nothing showed up" helps too.

Want to turn it into code? [docs/ADD_A_CAR.md](docs/ADD_A_CAR.md) shows which file to open.

## What CarBridge won't do

- **Control your car.** No locks, no windows, no commands of any kind.
- **Make up values.** A missing reading stays missing. It never becomes zero, off or closed.
- **Phone home.** No account, no analytics, no server. Its only network use is a Wi-Fi OBD adapter on your own network, if you add one.
- **Replace your dashboard.** It is an experiment. Set it up while parked, and trust the car's own instruments and camera first.

## The story

I wanted the readings from my car on my own Android head unit. To get them, I first needed USB debugging, so I could connect the unit to my computer.

I tried every way I could find to turn it on. None of them worked. I tried many apps that read car data. None of them helped.

But the screen already had an app that was getting that data from the car. So I built CarBridge to read it from there.

It solved the problem for me. If you are stuck at the same point, I hope it helps you too.

## Questions people ask

<details>
<summary><b>Will it work in my car?</b></summary>
<br>

The screen matters more than the car. It needs Android 8 or newer, and its own car app should already show things like open doors. Only one car is confirmed so far, so nobody can promise yours. Please [send a report](https://github.com/ThisisOmar-here/carbridge/issues/new/choose) either way.

</details>

<details>
<summary><b>Do I need an OBD adapter?</b></summary>
<br>

No. You can add an ELM327 adapter over Bluetooth or Wi-Fi for engine data, such as RPM and coolant temperature. That part has not been tested in a car yet.

</details>

<details>
<summary><b>Does it work with Android Auto, CarPlay or a factory screen?</b></summary>
<br>

No. It needs an aftermarket head unit that runs full Android and lets you install apps.

</details>

<details>
<summary><b>Why does it ask for so many permissions?</b></summary>
<br>

Each kind of screen hides the data in a different place. Reading the factory app's screens is off until you turn it on. [docs/PRIVACY.md](docs/PRIVACY.md) explains every permission, one by one.

</details>

<details>
<summary><b>Is there an APK to download?</b></summary>
<br>

Not yet. For now you build it yourself with one script. Be careful with copies from other sites: this repo doesn't publish any.

</details>

## Contributing

Pull requests are welcome. The three most useful things right now:

- **Try it in another car or on another screen**
- **Fix speed or hybrid flow** on the 2013 Camry Hybrid
- **Translate the app**

Run `./test.sh` before you send one (`.\test.ps1` on Windows). It needs only a JDK, no car and no phone. The rest is in [CONTRIBUTING.md](CONTRIBUTING.md).

If CarBridge is useful to you, a ⭐ helps other people find it.

## License

[Apache 2.0](LICENSE). CarBridge is not affiliated with Toyota or with any head unit or CAN box maker. Product names belong to their owners.
