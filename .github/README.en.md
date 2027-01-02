# StradaOS-W204

[Srpski](README.md) · **English**

A modified version of the [StradaOS](https://github.com/lordnordic-debug/StradaOS) launcher for the Android head unit in a Mercedes W204. The map fills the whole screen, and the car, climate, doors, distance and phone all share that view.

<img src="../docs/w204/en/pocetni.webp" alt="Home screen: full-screen map, 3D car, speed, speed limit sign, distance and music" width="100%">

> [!NOTE]
> This is **not the official StradaOS**. The original is made by [lordnordic-debug](https://github.com/lordnordic-debug/StradaOS) and contributors, and for any other screen you should get their version from [stradaos.org](https://stradaos.org/). The changes here are for one car, made since November 2026 on top of the original **2.63.0**.

## Before and after

Same screen (1280×480), same spot on the map, same song.

| Original 2.63.0 | This version |
|---|---|
| <img src="../docs/w204/original.webp" alt="Original home screen: vehicle card, map in the middle and an app bar"> | <img src="../docs/w204/en/pocetni.webp" alt="This version's home screen: full-screen map"> |

Every change in the code: [comparison with the original 2.63.0](https://github.com/marinkovicPavle/StradaOS-W204/compare/9a87d2a3223c91c01153055e43c95c05a01a9613...main).

## What was changed

<table>
<tr>
<td width="50%"><img src="../docs/w204/en/voznja.webp" alt="Home screen while driving"></td>
<td width="50%"><b>Full-screen map</b><br>Once the car moves, the card with the 3D model slides away and the map stays. Bottom left: speed, the limit on that road, today's distance and how far the next oil change is.</td>
</tr>
<tr>
<td><b>Day theme</b><br>The light or dark theme can follow the car's lights. At night the 3D model has its headlights on too, and you spin it with your finger.</td>
<td><img src="../docs/w204/en/pocetni-dan.webp" alt="Home screen in daylight"></td>
</tr>
<tr>
<td><img src="../docs/w204/en/vrata.webp" alt="Red notice: front left door open while driving"></td>
<td><b>Open doors</b><br>A small notice at the top replaces the factory one that covers the whole screen. Orange when parked, red while driving.</td>
</tr>
<tr>
<td><b>Climate</b><br>A bar at the bottom shows up when you change something on the climate control and highlights that change. It is display only; you still use the buttons in the car.</td>
<td><img src="../docs/w204/en/klima.webp" alt="Climate bar with the temperature highlighted"></td>
</tr>
<tr>
<td><img src="../docs/w204/en/kilometri.webp" alt="Distance today, since start and by day"></td>
<td><b>Distance</b><br>Since start, today and the last 7 days. It comes from the car's own odometer, so driving with CarPlay open counts too.</td>
</tr>
<tr>
<td><b>Quick toggles</b><br>Tap Wi-Fi and Bluetooth at the top for a panel with toggles and brightness. You pick the tiles.</td>
<td><img src="../docs/w204/en/prekidaci.webp" alt="Quick toggles panel"></td>
</tr>
<tr>
<td><img src="../docs/w204/en/aplikacije.webp" alt="Apps panel"></td>
<td><b>Apps and CarPlay</b><br>Apps open in a panel instead of a bottom bar. CarPlay and Android Auto are one card that shows whether the phone is connected.</td>
</tr>
<tr>
<td><b>COMAND knob</b><br>Every button can be reached by turning and pressing, and a ring shows where you are. “Learn the knob” stores the keys your knob sends.</td>
<td><img src="../docs/w204/en/tockic.webp" alt="Blue ring around the next-song button"></td>
</tr>
</table>

### What the pictures don't show

| Change | What it does | Code |
|---|---|---|
| Don't ask which launcher to use | The unit stops asking what to open at every start, and StradaOS opens by itself | [`NoAsk`](../app/src/main/java/com/stradaos/launcher/NoAsk.java), [`HomeWatch`](../app/src/main/java/com/stradaos/launcher/HomeWatch.java) |
| Song from the phone | Title and buttons work through the factory Bluetooth, and the sound switches to the phone without opening the factory app | [`Wwc2Bt`](../app/src/main/java/com/stradaos/launcher/Wwc2Bt.java), [`Wwc2Sound`](../app/src/main/java/com/stradaos/launcher/Wwc2Sound.java) |
| Phone signal and battery | Bars next to the Bluetooth icon; needs root | [`PhoneLevel`](../app/src/main/java/com/stradaos/launcher/PhoneLevel.java) |
| Outside temperature | From the car's sensor, in the top bar | [`Wwc2`](../app/src/main/java/com/stradaos/launcher/Wwc2.java) |
| Sharper map | Drawn at full resolution and rotated to the direction of travel | [`LiveMapView`](../app/src/main/java/com/stradaos/launcher/LiveMapView.java), [`Follow`](../app/src/main/java/com/stradaos/launcher/Follow.java) |
| Less work for a slow processor | The map rests while the car stands still: 0.3% CPU instead of 9.3% on an emulator. Not measured on the unit | [`Lite`](../app/src/main/java/com/stradaos/launcher/Lite.java), [`NextFrame`](../app/src/main/java/com/stradaos/launcher/NextFrame.java), [`Aot`](../app/src/main/java/com/stradaos/launcher/Aot.java) |
| Correct date | The GPS in some units returns a date 19.6 years in the past; the display and the distance use the corrected one | [`Clock`](../app/src/main/java/com/stradaos/launcher/Clock.java) |
| Screen off | Black screen at the press of a button, music keeps playing | [`Main`](../app/src/main/java/com/stradaos/launcher/Main.java) |
| Factory app icons | Redrawn in the StradaOS style | [`FactoryIcons`](../app/src/main/java/com/stradaos/launcher/FactoryIcons.java) |
| Serbian | The whole interface, in Latin and Cyrillic script | [`sr.txt`](../app/src/main/assets/i18n/sr.txt), [`sr-Cyrl.txt`](../app/src/main/assets/i18n/sr-Cyrl.txt) |

### What comes from the original

Everything else: navigation and offline maps, themes, OBD-II, StradaOS Link, maintenance reminders, backup and the other 14 languages. See the [original README](../README.en.md). Sending reports to the original's authors is turned off here, so they don't get errors from this version. Data and permissions are described in [PRIVACY.md](../PRIVACY.md) (in Spanish).

## Which unit it is for

| Car | Mercedes W204 |
|---|---|
| Factory system on the unit | wwc2 (`com.wwc2.*` apps) |
| Android | 8.1 |
| Processor and memory | MediaTek MT6580, 1 GB RAM |
| Screen | 1280×480 |

Doors, climate, distance, outside temperature and the song from the phone work only on wwc2 units. The full-screen map, the 3D car, the knob and Serbian don't depend on that, but they have only been tried on this one.

**Tested in the car (January 1, 2027):** the version based on 2.59, with the new home screen. The 2.63 base, the speed limit sign and the latest knob fix have so far only been checked with tests on a computer.

## Install

The ready-made APK in [releases](https://github.com/marinkovicPavle/StradaOS-W204/releases) is from December 23, 2026 and **does not have the new home screen**. To get what the pictures show, build your own. You need JDK 17 and Android SDK 35:

```bash
git clone https://github.com/marinkovicPavle/StradaOS-W204.git
cd StradaOS-W204
./gradlew assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. It installs as “StradaOS Prueba”, next to the original if you already have it.

After the first start:

1. **Settings → System → Language**: pick yours.
2. **Settings → Your vehicle → Head unit**: turn on the door notice and the climate bar. Android asks for the “Display over other apps” permission.
3. **Settings → System**: “Learn the knob”, and “Don't ask which launcher to use” if the unit asks at every start.

The app still tells you when a new version of the original comes out. This version is not updated that way.

## Branches

| Branch | What is in it |
|---|---|
| [`main`](https://github.com/marinkovicPavle/StradaOS-W204/tree/main) | this version |
| [`original`](https://github.com/marinkovicPavle/StradaOS-W204/tree/original) | the untouched original 2.55.1, where merging started |

Commit messages and code comments for the changes are in Serbian; the original's are in Spanish.

## License and credits

[GNU GPL v3.0](../LICENSE), the same as the original.

- **StradaOS**: [lordnordic-debug](https://github.com/lordnordic-debug/StradaOS) and contributors. Their credits for maps, weather and libraries are in the [original README](../README.en.md).
- **3D car**: “Mercedes-Benz W204 2007-2014” by [Mercedesiarz_2025](https://sketchfab.com/szymonpasterczyk), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The wheels, badge and materials were changed.
- **Ideas and some code** for startup, lights and the 3D car: [LiteDash](https://github.com/IrvingGuerra/litedash) (GPL-3.0).
- **Names of wwc2 signals**: [NetworksService2](https://github.com/Vampaire27/NetworksService2). No code was taken.
- **Map in the pictures**: a simplified drawing of central Belgrade made from data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

The pictures were made from the app's real screens, on a computer, with made-up data (song, mileage, phone).

This project is not affiliated with Mercedes-Benz, Google or Apple. Names and marks belong to their owners. Don't change settings while driving.
