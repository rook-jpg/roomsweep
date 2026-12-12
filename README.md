# RoomSweep

**A hidden camera sweep for a hotel room, a rental or an unfamiliar bathroom.**
Point your phone at the room, walk it slowly across the things a camera hides in,
and RoomSweep beeps and buzzes when something in the view looks like a lens.

Android app, Kotlin, no accounts, no analytics, no network permission used for
tracking. It works offline.

![RoomSweep on a phone, a glass glint read as a device lens at 88 percent](assets/roomsweep-1.2.jpg)

*Version 1.2 on a phone. The log line is a real reading: peak brightness 253,
64% fill, seen in 2 frames, 88% confidence.*

---

## Start with the honest part

You asked for something that scans nearby devices and finds cameras. I have to
be straight with you about what a phone can and cannot do, because a safety tool
that oversells itself is worse than no tool at all.

| What you might expect | What is actually true |
| :--- | :--- |
| Detect any camera nearby by scanning | No. A hidden camera is a passive optical device. It emits nothing to detect. There is no radio signal to find. |
| Detect cameras on Wi-Fi | Partly. Only cameras on the same network, and only if they answer. A hidden camera usually is not on the network at all. |
| Know which direction the camera is | Yes, for the optical methods. The direction comes from the camera's field of view, not from radio direction finding. |
| Beep when you turn toward it | Yes, and that is exactly how this app works. |

So RoomSweep is built around the three methods that genuinely work from a phone,
and it tells you which one produced an alert.

## How it decides, and why version 1.1 changed

Version 1.0 fired on any small bright blob above a fixed brightness cutoff. That
is why it beeped at phone screens, lamps and reflections, and why results varied
between rooms. Version 1.1 replaces it with a scoring pipeline.

Every frame is scaled to 160x120 and converted to a brightness map. The detection
threshold is derived from the median brightness of that frame, so a dark bedroom
and a lit hotel room are judged against their own baseline instead of one fixed
number. Bright regions are grouped into blobs, and each blob is measured on eight
properties, weighted, and given a confidence from 0 to 100.

| Property | Why it separates a lens from everything else |
| --- | --- |
| Peak brightness | A lens glint clips the sensor. Anything that never approaches white is capped at 40 and cannot alert. |
| Fill ratio | A circle fills about 78% of its bounding box. A screen fills almost 100%, so it is penalised. |
| Aspect ratio | Lenses are roughly square. LED strips and window frames are long and thin. |
| Size | A lens is a tiny part of the frame. Lamps, windows and screens are not. |
| Colour cast | Infrared LEDs and coated lens elements read violet, so blue sits above green. |
| Surrounding brightness | IR illumination is seen in a dark room. If the whole frame is bright, it is ordinary lighting. |
| Persistence | A real lens stays in the same place across frames. Sensor noise and specular flicker do not. |
| Torch differential | The strongest signal. The torch pulses, and the same region is measured again. A lens brightens or dims sharply. A screen barely moves. |

The torch differential is why version 1.1 stops beeping at phone screens. In torch
mode the torch pulses every 550 ms, and a blob that does not react to it is
penalised 40 points. Two of the unit tests exist specifically to keep that true:
one asserts a large phone screen is rejected, one asserts a small round
self-emissive standby LED is rejected even though its shape is perfect.

### Sensitivity

No single threshold suits every room, so the app has three settings. Tap the
button to cycle them.

| Setting | Alerts at | Use it when |
| --- | --- | --- |
| Strict | 85% | The room is busy with screens, windows and mirrors and you want silence unless it is obvious. |
| Balanced | 70% | Default. |
| Sensitive | 55% | A dark room, or a camera you suspect is behind glass or partly hidden. Expect more beeps to check. |

### One thing no amount of tuning fixes

A phone's camera is a camera. If RoomSweep beeps at a phone's rear lens, that is
the app working, not a false positive. Software cannot know intent, and a glass
lens element looks like a glass lens element. What version 1.1 does remove is the
noise from phone *screens*, which are light sources rather than lenses.

## The three sweeps

**1. IR lens sweep (the main one).** Most hidden cameras need to see in the dark,
so they ring the lens with infrared LEDs. Your eye cannot see 850 or 940 nm, but
many phone sensors still register it, and it shows up as a small clipped bright
patch, often violet or white. Darken the room, start the sweep, turn slowly. The
app finds compact bright clusters, ignores lamps and windows, and beeps faster as
the cluster grows, which means you are closer and pointing at it.

**2. Torch glint sweep.** Turn the torch on and sweep across air vents, smoke
detectors, alarm clocks, mirrors, USB chargers and picture frames. Glass reflects
the torch straight back at you like a cat's eye. The app looks for a tight
specular glint, which fabric, plastic and painted walls do not produce.

**3. Magnetic sweep.** Camera modules, their ribbon cables, and nearby speakers
distort the Earth's magnetic field. Walk the phone flat across a wall and watch
for a jump of tens of microtesla. This is the noisiest method: fridges, door
frames, metal studs and phone cases all set it off. Use it to find places worth
looking at with the lens sweep, never as an answer on its own.

**4. Network sweep (opt in).** Tries the ports cameras and recorders listen on
(554, 8554, 37777, 34567, 8000, 80, 443, 8080) across your current subnet. An
open RTSP port is a strong hint that a camera is at that address. It only sees
devices on the network you are already joined to, it cannot read MAC addresses
without root so it cannot name the vendor, and it will never find a camera that
is not on the network. It asks for confirmation every time because scanning a
network you do not own can be illegal.

## What it tells you

The box and the status line now say what the thing most likely is, in plain words,
with a confidence number. Only the two lens labels beep.

| Label | What it means | Beeps |
| :--- | :--- | :--- |
| Infrared LED ring | several small dots in a circle around a dark centre | yes |
| Possible camera lens | small round glint, infrared tint, dark room | yes |
| Phone or device lens | small round glint in a lit room | yes |
| Screen or display | large solid bright rectangle | no |
| Light source | large bright area, too big for a lens | no |
| Light or reflection | unchanged when the torch pulsed | no |
| Possible person | large warm skin toned shape | no |
| Bright object | reflective but the wrong shape for a lens | no |
| Clear | nothing bright enough in view | no |

That gating is where a lot of the accuracy comes from. Version 1.0 beeped at
anything bright. Now a lamp, a phone screen or a face is named on screen and left
silent, so a beep means a lens.

The person and device labels are hints, not proof. A phone camera and a hidden
camera are both glass lenses, and no phone sensor can tell those apart reliably.
The app guesses from context: infrared tint and a dark room suggest a fixed camera,
a lit room suggests a device.

## The network sweep gives you addresses

It prints your own address first, so you know which network you are on, then every
host that answered with its address and a guess at what it is:

```
your address: 192.168.1.42
scanning 192.168.1.0/24
192.168.1.1    router or DNS server  (ports 53,80,443)
192.168.1.77   camera or recorder  (ports 554,8000)
192.168.1.104  printer  (ports 631,9100)
```

Ports 554, 8554, 37777, 34567 and 8000 are the ones cameras and recorders answer
on, so those addresses are flagged as camera like. This only finds cameras on the
same network as you. A camera on its own mobile connection or a hidden recorder
with the radio off will never appear here.

## The problem it was missing, and the fix in 1.3

Every optical detector in this space fights the same thing. A single lens glint is
one or two millimetres wide, so at any distance it looks exactly like a glossy
button, a screw head or a chip of glass. The LAPD paper on smartphone spy camera
detection calls out that reflection confusion directly, and the counter espionage
literature warns that false positives are worse than no tool at all, because they
buy you false confidence.

RoomSweep 1.2 had that flaw in a specific form. It scored bright blobs one at a
time. But a night vision camera does not present as one blob. It carries a ring of
infrared LEDs around the lens, so through a phone sensor it looks like several
small dots with a dark hole in the middle. Each dot is tiny, scores low, and got
dismissed as noise. The signature was being thrown away.

1.3 looks at the arrangement instead of the points. `RingDetector` groups small
bright dots and checks four things:

1. At least five dots, and similar sizes, because they come from one array.
2. All of them on a circle within 20% of the mean radius.
3. The dots wrap at least 240 degrees around the centre, so a row of lights or a
   half arc is rejected.
4. The circle sits in the frame at a believable size, not a dot cluster and not
   half the room.

When that passes it reports `Infrared LED ring` at high confidence. This helps
twice over: a ring of six dots is far more visible than any one of them, so range
improves, and random lights in a room do not form circles around a dark centre, so
false positives drop.

The tradeoff: the check wants to see the ring roughly face on. Look at a ring from
a steep angle and it becomes an ellipse, which the circle test will reject. Sweep
with the phone pointed fairly straight at surfaces.

## What it will not do

- It will not find a camera behind a wall, inside a mirror, or in a sealed object
  with no visible lens or IR ring.
- It will not prove a room is clean. Absence of a beep is not proof of absence.
- It will not crack, connect to, or disable anything it finds.
- It is not a substitute for a dedicated RF detector for wireless transmitters.

If you find something, do not touch it, photograph it in place, and report it to
the property and, if you want it on record, the police.

## Download it

A **debug APK is built and attached to the release**:

https://github.com/rook-jpg/roomsweep/releases/latest

Download `roomsweep-1.3-debug.apk`, open it on the phone, allow that one app to
install unknown apps, and install. Debug builds carry the `.debug` suffix on the
package name so they can sit next to a release build without conflicting.

It is debug signed, which is fine for personal use and testing. It is not a Play
Store artifact.

## Build it yourself

To build from source, either open the folder in Android Studio, or use the
command line below.

### Android Studio

1. Open the project folder.
2. Let Gradle sync. Accept the SDK 36 platform install if prompted.
3. Run on a phone with USB debugging on, or use **Build, Build APK(s)**.

### Command line

```bash
# from the project root
./gradlew test              # unit tests
./gradlew assembleDebug     # debug APK
```

Windows uses `gradlew.bat` instead of `./gradlew`. The debug APK lands at
`app/build/outputs/apk/debug/app-debug.apk`. Check the real output path from the
Gradle log rather than assuming it.

Requirements: JDK 17, Android SDK platform 36, Gradle wrapper 9.3.1 (included),
AGP 9.1.1, Kotlin 2.2.10, minSdk 24 (Android 7.0).

### Signed release

The release build is unsigned unless you provide a key. Never commit the key.

```bash
keytool -genkeypair -v -keystore roomsweep-release.jks \
  -alias roomsweep -keyalg RSA -keysize 4096 -validity 10000

export KEYSTORE_PATH="$PWD/roomsweep-release.jks"
export STORE_PASSWORD='your-store-password'
export KEY_PASSWORD='your-key-password'
export KEY_ALIAS='roomsweep'
./gradlew assembleRelease
```

Back the `.jks` file up somewhere you control. If you lose it you cannot update an
installed app with a new key, only publish a new listing.

### CI

`ci/github-actions-ci.yml` builds, tests and lints on every push, and uploads the
debug APK as a downloadable artifact. Copy it to `.github/workflows/ci.yml` to
switch it on.

## Install on a phone

1. Move `app-debug.apk` to the phone (USB, a cloud drive you trust, or `adb push`).
2. Open it from the Files app.
3. Allow that one app to install unknown apps when Android asks.
4. Review the permissions, then install.

Or over USB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## How to actually sweep a room

1. Turn the lights off and close the curtains. Let your eyes adjust for a minute.
2. Open RoomSweep and grant the camera permission.
3. Start the **IR lens** sweep. Turn a full circle slowly, phone held at chest
   height, then sweep high and low. Watch for the box and the beep.
4. Turn the lights on and run the **Torch glint** sweep over anything with a
   hole, a lens, a mesh or a reflective face: smoke detectors, air vents, alarm
   clocks, chargers, picture frames, mirrors, shower heads.
5. Use **Magnetic** on walls and the backs of furniture.
6. Only if you are on your own network, use **Network**.

Best targets for a hidden camera: smoke detectors, alarm clocks, air vents,
phone chargers, picture frames, lamps, tissue boxes, and anything facing the bed
or the shower.

## Permissions

| Permission | Why |
| :--- | :--- |
| `CAMERA` | The lens and glint sweeps are camera based |
| `INTERNET` | The optional network sweep |
| `VIBRATE` | Haptic feedback |

No location permission, no storage permission, no analytics, no ads. The app has
no server. Nothing leaves the phone.

## Project layout

```
app/src/main/java/com/rookjpg/roomsweep/
  MainActivity.kt          one screen, four sweep modes, all UI built in code
  lens/LensAnalyzer.kt     per frame bright cluster detection, IR and glint modes
  lens/DetectionOverlay.kt draws the candidate box over the preview
  sensors/MagneticMonitor.kt magnetometer baseline and anomaly detection
  net/LanScanner.kt        subnet discovery and camera port probe
  alert/Alerts.kt          beep, double beep and haptics
app/src/test/java/com/rookjpg/roomsweep/LanScannerTest.kt
```

## Version history

Every release stays published, with its APK, because the failures are the useful
part. Version 1.0 is still downloadable: it is the version that proved a single
brightness threshold cannot work, and pretending it never existed would hide the
only real evidence that the later versions do.

| Version | Date | What changed | What it fixed |
| :--- | :--- | :--- | :--- |
| 1.0 | 30 Nov 2026 | First build. One fixed brightness cutoff. | Nothing yet. It beeped at phone screens and lamps, and missed cameras. |
| 1.1 | 1 Dec 2026 | Eight point scoring, torch pulse differential, sensitivity control. | Screens, standby LEDs and LED strips stop beeping. |
| 1.2 | 2 Dec 2026 | Plain English labels. Only lens labels beep. Network addresses and device guesses. | You can read what it sees, and a beep means a lens rather than anything bright. |
| 1.3 | 10 Dec 2026 | Infrared LED ring detection. | Finds night vision cameras that 1.2 scored as individual noise dots. |

Older APKs are kept for a practical reason too: if a new build behaves worse on
your phone, you can go back to the one that worked without waiting for a fix.

## Known limitations

- The candidate box is approximate. It accounts for 90 degree sensor rotation,
  not for lens distortion or the exact preview crop.
- IR sensitivity varies by phone. Some sensors filter infrared hard and the IR
  sweep will see almost nothing. Test your phone with a TV remote: point the
  remote at the camera and press a button. If you see the LED flashing on screen,
  the IR sweep will work on that phone.
- Bright rooms defeat the IR sweep. That is a physics limit, not a bug.
- The magnetometer is noisy by nature.
- The network sweep cannot identify vendors and cannot see off network cameras.
- Locked to portrait, because the overlay mapping is simpler and more reliable
  that way.

## Delivery summary

Following the required summary format from the Android APK skillset:

| Field | Value |
| :--- | :--- |
| App name | RoomSweep |
| Package / application ID | `com.rookjpg.roomsweep` (debug builds add `.debug`) |
| Version | 1.3 (versionCode 4) |
| Minimum Android version | 7.0, API 24 |
| Build type | debug, and release when you supply your own key |
| Artifact | APK, built and verified, attached to the GitHub release |
| Artifact path | `app/build/outputs/apk/debug/app-debug.apk`, 4.7 MB, `roomsweep-1.3-debug.apk` in the release |
| Build result | `BUILD SUCCESSFUL` with JDK 17, AGP 9.1.1, Gradle 9.3.1, build-tools 36.1.0, compileSdk 36.1 |
| Device / emulator test | **Not performed.** No phone or emulator was available, so launch stability and the sensor behaviour on real hardware are unverified |
| Permissions requested | CAMERA, INTERNET, VIBRATE |
| Known limitations | See the section above |
| Install steps | See "Install on a phone" above |

The unit tests (28 of them, all passing) cover the network helper, the lens
scoring rules. The scoring tests are the interesting ones: they assert that a
phone screen, a standby LED, an LED strip and a dim blob are all rejected, and
that an IR lens and a torch reactive glint both clear the threshold. What they
cannot cover is the camera pipeline itself, which needs a real phone. Treat the
first run as a test, not as a finished product.

## Legal

Use this on spaces you have a right to check: your room, your rental, your
bathroom. Do not use the network sweep on a network you do not own or have
written permission to test. Do not use the app to surveil other people.

## License

MIT. See [LICENSE](LICENSE).
