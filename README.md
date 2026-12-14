# Hearth: Bluetooth home-appliance control

A CSE322 project on the TM4C123GH6PM LaunchPad (EK-TM4C123GXL). A phone switches a 220 V lamp
and a power plug through relays, watches a magnetic door switch, and gets the room temperature
from an LM35 every second, with an alarm above a limit set from the phone. **Hearth** is the
app for it, on iPhone and Android.

<p align="center">
  <img src="docs/images/app-home.png" width="250" alt="Home screen: temperature, lamp, plug, door and sensors">
  &nbsp;
  <img src="docs/images/app-temperature.png" width="250" alt="Temperature chart with the alarm limit">
  &nbsp;
  <img src="docs/images/app-door-log.png" width="250" alt="Door log grouped by day">
</p>

| Folder | What is in it |
|---|---|
| `firmware/` | Register-level C firmware (no TivaWare), GCC Makefile, linker script |
| `app/` | Hearth, the SwiftUI iPhone app (iOS 18+), with Siri and Shortcuts |
| `android/` | Hearth for Android (8.0+), in Kotlin and Jetpack Compose |
| `homebridge/` | Homebridge plugin: the board in Apple Home through a Pi or computer |
| `bridge/` | ESP32 firmware: the board in Apple Home on its own, and a BLE link for the app |
| `tools/serial_console.py` | Talks to the board the way the app does, plus a protocol self-test |
| `tools/board_sim.py` | A simulated board on a pseudo-terminal, for testing without hardware |
| `docs/wiring.html` | Interactive wiring guide: low voltage, extras, power board hole by hole, 220 V, cable list |
| `cad/` | 3D-printed parts: Fusion script and model, STEP, STL files, ready-to-slice project |

## How it connects

```
 iPhone (Hearth) ──BLE──> HM-10   ──UART5 (PE4/PE5)─┐
 Android / test app ───> HC-05   ──UART1 (PB0/PB1)─┼──> TM4C123 ──> relays, door, LM35, extras
 Laptop ──────────USB──> debug port ─UART0 (PA0/PA1)─┘
```

iPhones can't use the HC-05: it speaks Bluetooth Classic serial, which iOS only allows for
Apple-certified accessories. So the board also carries an HM-10 Bluetooth LE module for the
iPhone. All three links use the same text protocol and can be connected at the same time.
The HC-05 stays wired exactly as the spec says, so the course test setup still works.
**Check with the TA that an iPhone app over BLE is acceptable for the demo.**

The board can also join Apple Home, through a Raspberry Pi or computer on its USB port, or
through an ESP32 in place of the HM-10. See [Apple Home](#apple-home-homekit).

## Pin map (fixed by the course)

| Part | Module pin | LaunchPad | Header |
|---|---|---|---|
| Lamp relay | IN2 (K2) | PA2 | J2 pin 10 |
| Plug relay | IN1 (K1) | PA3 | J2 pin 9 |
| Door switch | one wire (other to GND) | PA4 | J2 pin 8 |
| LM35 | OUT | PE3 / AIN0 | J3 pin 9 |
| HC-05 | TXD | PB0 / U1Rx | J1 pin 3 |
| HC-05 | RXD | PB1 / U1Tx | J1 pin 4 |
| 5 V supply | GND | GND | J2 pin 1 |

Relays, HC-05 and LM35 run from the external 5 V supply; its GND joins the LaunchPad GND.
The LaunchPad runs from its debug USB cable. See `docs/wiring.html` for the full drawing.

## Extras

None of these use a required pin, and the firmware skips any that aren't fitted.

| Part | Module pin | LaunchPad | Header | Firmware |
|---|---|---|---|---|
| HM-10 BLE module | TXD / RXD (VCC 5 V) | PE4 (U5Rx) / PE5 (U5Tx) | J1 pin 5 / 6 | on: the iPhone link |
| PIR HC-SR501 | OUT (VCC 5 V) | PA5 | J1 pin 8 | on: `MOTION:1/0` |
| Active buzzer, 5 V | through a 2N2222 and 1 kΩ | PA6 | J1 pin 9 | on: 2 Hz for the temperature alarm, 5 Hz for gas |
| 0.96" I²C OLED (SSD1306 / SH1106) | SCL / SDA (VCC **3.3 V**) | PB2 / PB3 | J2 pin 2 / J4 pin 3 | on: status screen |
| SG90 servo latch | signal (power from 5 V) | PB4 (M0PWM2) | J1 pin 7 | on: `LOCK:1/0` |
| Light sensor (LDR module) | AO (VCC 3.3 V) | PE2 / AIN1 | J3 pin 8 | off until wired: `FEATURE_LIGHT` |
| MQ-2 gas sensor | AO via 10k/20k divider | PE1 / AIN2 | J3 pin 7 | off until wired: `FEATURE_GAS` |
| On-board RGB LED, SW1, SW2 | — | PF1-PF4, PF0 | on board | on: LED shows lamp/plug/alarm, buttons toggle relays |

The light and gas inputs are off by default because an unconnected analog pin reads random
values and could raise a false gas alarm. Wire the sensor, set the flag to `1` in
`firmware/src/config.h`, and re-flash. Power the servo from the 5 V supply, not the LaunchPad:
an SG90 can draw over 500 mA while it moves.

## Protocol

ASCII lines ending in `\n`, 9600 baud on the HC-05 and the HM-10 (115200 on USB). `\r` is
ignored and commands are case-insensitive.

**Spec messages** (every link):

| Direction | Message | Meaning |
|---|---|---|
| app → board | `LAMP:1` / `LAMP:0` | lamp relay on / off |
| app → board | `PLUG:1` / `PLUG:0` | plug relay on / off |
| app → board | `LIMIT:30` | temperature limit in °C (whole number, −999…999) |
| app → board | `STATUS?` | ask for the full state |
| board → app | `TEMP:27.5` | every second (mean of 10 samples, each 64× hardware-averaged) |
| board → app | `DOOR:OPEN` / `DOOR:CLOSED` | on every (debounced) door change |
| board → app | `ALARM:1` / `ALARM:0` | temperature crosses above the limit / back to it or below |
| board → app | `ACK:<command>` | an accepted command, sent to every link so all phones stay in sync |
| board → app | `ERR:<command>` | command not understood, sent only to the link that sent it |

**Extra messages** go to links with extras on: USB and the HM-10 from boot, and the HC-05
after it sends `EXT:1`. A course test tool on the HC-05 therefore sees only the lines above.

| Direction | Message | Meaning |
|---|---|---|
| app → board | `EXT:1` / `EXT:0` | turn extra messages on / off for this link |
| app → board | `LOCK:1` / `LOCK:0` | servo latch; `LOCK:1` is refused (`ERR`) while the door is open |
| board → app | `LAMP:x` / `PLUG:x` | SW1 / SW2 on the LaunchPad toggled a relay |
| board → app | `MOTION:1` / `MOTION:0` | PIR sensor |
| board → app | `LIGHT:0…100`, `GAS:0…100` | sent when the value changes by a few percent |
| board → app | `GASALARM:1` / `GASALARM:0` | gas above 40 % / back below 30 % (after a 60 s warm-up) |
| board → app | `LOCK:x`, `OLED:x`, `FW:1.1.0` | latch state, display found, firmware version |

Lines starting with `#` are diagnostics, sent on USB only.

**`STATUS?` reply format (our choice; the spec does not define it, so confirm it with the TA):**

```
ACK:STATUS?
LAMP:1
PLUG:0
DOOR:CLOSED
TEMP:27.5
ALARM:0
LIMIT:30        <- from here on, only on links with extras on
MOTION:0
LOCK:0
OLED:1
FW:1.1.0
```

It reuses the normal message forms, so the app needs one parser. The app adds a door-log entry
only when `DOOR:` *changes*, so a status reply never logs a fake event.

## The iPhone app

**Public beta:** [join on TestFlight](https://testflight.apple.com/join/sWSXk3XX) (iOS 18 or
later). Hearth needs the HM-10 or the ESP32 bridge on the board, or nothing at all in demo
mode.

- **Lamp and plug** switches. A switch shows the change straight away and settles once the
  board's `ACK` arrives. If no `ACK` comes within 3 s, the app says the command was lost.
- **Temperature** updates every second, with a chart of the last 5, 15 or 30 minutes and the
  low, average and high. The alarm limit is set from the app (`LIMIT:n`). When the alarm
  starts, the app shows an alert, or a notification if it's in the background.
- **Door** status, plus a **door log** saved on the phone with the phone's clock. The log is
  grouped by day and shows how long the door was open. You can filter it, swipe to delete
  entries, and export it as CSV.
- **Extras** appear when the board has them: motion, light, gas alarm, door latch.
- **Demo board** runs simulated firmware inside the app, so every feature works with no hardware.
- **Console** shows the raw protocol lines and can send any command.
- **Siri and Shortcuts:** "Check my home in Hearth", "Turn on the lamp in Hearth",
  "What's the temperature in Hearth", "Is the door open in Hearth", "Lock the door with
  Hearth". Each action waits for the board's `ACK` before it reports success. If the board
  refuses, for example locking with the door open, Siri says why. Unlocking asks for Face ID
  first. The same actions are in the Shortcuts app for automations, along with setting the
  alarm limit.
- Reconnects to the last board on its own and stays connected in the background. °C or °F.

```bash
brew install xcodegen
```

```bash
cd app && xcodegen generate && open Hearth.xcodeproj
```

Built with Xcode 27 (iOS 27 SDK); runs on iOS 18 and later. The Xcode project is generated
from `app/project.yml`; after adding or removing files, run `xcodegen generate` again.

The tests cover protocol parsing, ACK tracking, door logging, the alarm and the demo board.
`HearthIntentTests` also runs every Siri action, out of process, against the installed app
and its demo board:

```bash
xcodebuild test -project app/Hearth.xcodeproj -scheme Hearth -destination 'platform=iOS Simulator,name=iPhone 18 Pro'
```

`app/scripts/testflight.sh` archives, signs and uploads a build to App Store Connect. It
numbers each build from the clock. To use your own Apple developer account, change
`DEVELOPMENT_TEAM` and the bundle ID in `project.yml`, and `TEAM_ID` in the script.

| Folder | Contents |
|---|---|
| `Protocol/` | Line framing, message parsing and commands (no UI, fully unit-tested) |
| `Link/` | CoreBluetooth link (HM-10 `FFE0` and Nordic UART modules) and the demo board |
| `Model/` | `HomeStore` (board state, pending commands, alarm, door logging) and the SwiftData door log |
| `Intents/` | Siri and Shortcuts actions (App Intents) |
| `Views/` | SwiftUI screens |

Privacy: the app collects nothing and makes no network connections ([PRIVACY.md](PRIVACY.md)).

## The Android app

<p align="center">
  <img src="docs/images/android-home.png" width="220" alt="Android home screen: temperature, lamp, plug, door and sensors">
  &nbsp;
  <img src="docs/images/android-temperature.png" width="220" alt="Android temperature chart with the alarm limit">
  &nbsp;
  <img src="docs/images/android-door-log.png" width="220" alt="Android door log grouped by day">
</p>

The same app for Android 8.0 and later: switches, temperature chart and alarm, door log,
extras, console and demo board. What's different from the iPhone app:

- **It connects to the HC-05 too**, over Bluetooth Classic, as well as to the HM-10 and the
  ESP32 bridge over BLE. An HC-05 may need pairing first in the phone's Bluetooth settings; its
  PIN is usually `1234`.
- While it's connected to a real board, it shows a permanent notification. Android needs that to
  keep the link, the door log and the alarms running in the background.
- Instead of Siri, it has quick-settings tiles for the lamp and plug, and shortcuts when you
  long-press the app icon.

Building needs a JDK (17 is the minimum; JDK 25 is what it has been built with) and the Android
SDK with platform 36.1. Set `ANDROID_HOME`, or open `android/` once in Android Studio.

```bash
cd android && ./gradlew assembleDebug
```

Turn on USB debugging on the phone, plug it in, and install the APK:

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

This is a debug build; there is no signed release yet. The unit tests cover framing, parsing,
ACK tracking, door logging, reconnecting and the demo board:

```bash
cd android && ./gradlew testDebugUnitTest
```

One more test runs the app's code against `tools/board_sim.py`. It's skipped unless
`HEARTH_BOARD` names the simulator's port; `BoardSimTest.kt` has the two commands.

| Folder (in `android/app/src/main/java/com/glacialhex/hearth/`) | Contents |
|---|---|
| `protocol/` | Line framing, message parsing and commands |
| `link/` | BLE and HC-05 links, the scanner and the demo board |
| `model/` | `HomeStore` (board state, pending commands, alarm) and the door log (Room) |
| `support/` | Settings, notifications, the background service, tiles and shortcuts |
| `ui/` | Compose screens |

The icons are Google's Material Symbols (Apache License 2.0).

## Apple Home (HomeKit)

Two ways to put the board in Apple Home. Pick one: with both, every accessory shows up twice.

| | [Homebridge plugin](homebridge/) | [ESP32 bridge](bridge/) |
|---|---|---|
| Runs on | A Raspberry Pi, Mac or PC running Homebridge | An ESP32 or ESP32-S3 in place of the HM-10 |
| Connects to the board by | The LaunchPad's USB cable | UART5 (PE4/PE5), the HM-10's wires |
| The Hearth app | Still uses the HM-10 | Connects through the ESP32 instead |
| Needs a computer left on | Yes | No |

Either way Home gets the lamp (light), plug (outlet), door (contact sensor) and temperature.
It also gets motion, light level, gas (smoke sensor) and the door latch (lock) once the
board reports them. Commands wait for the board's `ACK`. A refused command flips back in
Home, and a silent board shows **No Response** instead of old values.

## Build and flash the firmware (macOS)

```bash
brew install arm-none-eabi-gcc arm-none-eabi-binutils open-ocd
```

```bash
cd firmware && make && make flash
```

`make flash` uses OpenOCD over the LaunchPad's debug USB. It prints `Error: SRST error`
three times; that is normal for the ICDI and the board still programs, verifies and restarts.

### Windows

The `build/home_control.bin` file flashes with TI's LM Flash Programmer or UniFlash on an
x86/x64 Windows PC. On Windows on ARM (Parallels on an Apple Silicon Mac), the ICDI debug
driver does not install, so flash from macOS instead: in Parallels, Devices → USB & Bluetooth →
untick *In-Circuit Debug Interface* to hand the board to the Mac.

Keil, IAR or CCS: add `firmware/src/*.c` except `startup_gcc.c`, use the IDE's own
TM4C123GH6PM startup file, and name the handlers `SysTick_Handler`, `GPIOA_Handler`,
`UART0_Handler`, `UART1_Handler` and `UART5_Handler` in its vector table.

## Test over USB (no Bluetooth or app needed)

Everything the board sends also goes to the LaunchPad's USB serial port (115200 baud), and it
accepts commands from there too.

```bash
python3 tools/serial_console.py --test
```

```bash
python3 tools/serial_console.py
```

The first runs a 29-check protocol test; the second is an interactive console. Through a paired
HC-05: `--port /dev/cu.HC-05 --baud 9600` (Windows: `--port COM5`, needs `pip install pyserial`).

**No board?** `tools/board_sim.py` acts like firmware 1.1 on a pseudo-terminal: the same
replies, ACK/ERR rules, extras and gas-alarm hysteresis. Type room events into it
(`door open`, `temp 31.5`, `motion 1`, `gas 70`, `button lamp`):

```bash
python3 tools/board_sim.py --link /tmp/hearth-board --light --gas
```

```bash
python3 tools/serial_console.py --port /tmp/hearth-board --test
```

**What has been tested**

- **Firmware 1.0 on the real board (Dec 10, no parts connected):** flashing, 1 s `TEMP`
  reports, every command and ACK, `STATUS?`, `ERR`, CRLF and lower-case input, alarm set and
  clear when the limit changes, and the limit surviving a reset (EEPROM). With PE3 unconnected
  the ADC floats, so `TEMP` wanders around 28-30 °C until the LM35 is wired.
- **Firmware 1.1 on the real board (Dec 12, no parts connected):** flashed, and the
  29-check protocol test passes over USB. It covers commands and ACKs, `STATUS?` with the
  extras and `FW:1.1.0`, the alarm, `EXT:0`/`EXT:1`, and the latch refusing while the door
  is open. It builds without warnings (8.5 KB flash, 3.3 KB RAM).
  - Not yet tried with real parts: the OLED, servo, light and gas sensors, and the BLE link
    on UART5.
  - The 1.0 firmware is tagged `firmware-1.0` as a fallback.
- **App:** the unit tests pass, and every screen was checked against the demo board in the
  simulator, including the temperature alarm alert. Every Siri action passes against the
  demo board. The Bluetooth link has not been tested yet: the simulator has no Bluetooth,
  so it needs a real iPhone and an HM-10 or the ESP32 bridge.
- **Android app:** the unit tests pass, including the one against `board_sim.py`. Every screen
  was checked against the demo board on an Android 17 emulator, along with the alarm, gas and
  door notifications, the quick-settings tiles and the shortcuts.
  - With a board address that doesn't exist, both Bluetooth links keep retrying and the
    background service stays up.
  - Not yet tested: a real phone, or a real connection to the HC-05, HM-10 or ESP32 bridge.
  - Not yet tested: Android 8 to 16. Before Android 12 the app asks for location instead of the
    Bluetooth permission, and that path has never run.
- **Homebridge plugin:** tested against `board_sim.py` on macOS and on a Raspberry Pi
  (Debian 13, Homebridge 2.5).
  - The plugin's own tests pass on both.
  - A full Homebridge run on the Mac covered switching, the latch refusing with the door
    open, sensor events, and **No Response** once the board was gone.
  - Not yet run against the real board.
- **ESP32 bridge:** builds for the ESP32 and ESP32-S3, and its protocol code passes its unit
  tests. On a real ESP32 DevKit it boots, and HomeSpan validates all its accessories.
  - Not yet tested: talking to the board over UART5, Apple Home pairing, and the phone link.
- **Not yet tested:** the HC-05 link, relays, door switch and real temperatures.

## Settings (`firmware/src/config.h`)

| Setting | Default | Change it when |
|---|---|---|
| `RELAY_ACTIVE_LOW` | `1` (open-drain, LOW = on) | a relay is on when the app says off → `0` |
| `DOOR_CLOSED_LEVEL` | `0` | the app shows OPEN with the door closed → `1` |
| `TEMP_OFFSET_TENTHS` | `0` | the LM35 reads high/low against a thermometer |
| `TEMP_LIMIT_DEFAULT` | `30` | limit used before the app sends one |
| `OLED_COLUMN_OFFSET` | `0` | the picture is shifted on a 1.3" SH1106 display → `2` |
| `SERVO_LOCKED_US` / `SERVO_UNLOCKED_US` | `2000` / `1000` | the latch doesn't reach its end positions |
| `FEATURE_*` | on, except `LIGHT` and `GAS` | turn extras on or off |

## Firmware features beyond the spec

- Three serial links (USB, HC-05, HM-10) running side by side, with the extra messages kept
  off the HC-05 unless it asks for them.
- Interrupt-driven UARTs with ring buffers, so 9600 baud never blocks the main loop.
- Door switch on a GPIO edge interrupt with 30 ms debounce, plus a 250 ms safety re-check.
- OLED status screen: temperature in large digits, limit, lamp, plug, door, latch and sensors.
  It sends one 128-byte page per loop pass, so the display never delays the protocol.
- Servo door latch on hardware PWM. The pulses stop after the move, so the servo doesn't hum.
- Temperature limit stored in the TM4C123's internal EEPROM.
- Watchdog timer resets the board if the loop ever hangs (2 s).
- Relays switch off before the pins become outputs, so nothing clicks at reset.

## Parts for the extras

[`docs/shopping-list.html`](docs/shopping-list.html) lists everything to buy, down to screws,
pin headers and fuses, with quantities and what each is for. Four parts need care:

- **Buzzer:** a bare 5 V active buzzer, switched by a 2N2222 with a 1 kΩ resistor on its base.
  It draws about 55 mA, so it never goes straight on PA6. The firmware sets PA6 high to sound it.
- **Light and gas sensors:** the 4-pin modules with an **AO** pin. The gas sensor also needs a
  10 kΩ / 20 kΩ divider to keep AO under 3.3 V.
- **5 V supply:** 2 A or more runs everything. With less, power the ESP32 from its own USB cable.
- **Lamp holder:** a plain E27 one. A holder with its own motion sensor decides for itself when
  the lamp is lit, so the app can't be relied on to switch it. Motion comes from the HC-SR501,
  which reports to the app and Apple Home; it doesn't switch the lamp.

## 3D-printed parts (`cad/`)

![The printed parts](cad/preview.png)

Open `cad/hearth_plates_k1_petg.3mf` in OrcaSlicer to print: three plates for a Creality K1 with a
0.4 mm nozzle in PETG, 0.2 mm layers, 3 walls, 20 % infill, no supports. About 13 h 50 min and
400 g in all. Plate 3 (cable channels, motion sensor case) depends on almost nothing you have to
measure, so start with it. For another printer, use the files in `cad/stl/`; each already lies the way it prints.

| STL | Print | Size (mm) | What it is |
|---|---|---|---|
| `hub_base` + `hub_lid` | 1 each | 198 × 116 × 42, lid 18 | box for the LaunchPad, power board, ESP32, HC-05 and barrel jack; display, gas and light sensors sit in the lid |
| `button_pin`, `reset_pin` | 2, 1 | 27 and 25 long | reach SW1, SW2 and RESET through the lid; put them in from the inside |
| `relay_box` + `relay_lid` | 1 each | 97 × 77 × 37, lid 6 | relay module; one hole for each 220 V wire |
| `pir_case` | 1 | 61 × 42 × 34 | HC-SR501 motion sensor |
| `lm35_cap` | 1 | 34 × 15 × 26 | vented cap; its wires go through an 8 mm hole in the panel |
| `door_frame` + `door_leaf` | 1 each | 92 × 123 × 20, leaf 61 × 91 × 26 | door with its SG90 latch; the hinge pin is 1.75 mm filament |
| `cable_channel` + `cable_channel_lid` | 6 each | 100 long | one run for low voltage, a separate one for 220 V |
| `cord_clamp` | 2 | 29 × 10 × 14 | holds the mains lead so a pull never reaches the joints |
| `clamp_tab` | 16 | 18 × 9 × 2 | holds each board down by its edge; 14 used |

Screws: 32 × M3×25 with nuts and washers through a panel up to 12 mm thick (3 to 3.5 mm holes), 10 × M3×10 for the two
lids, 14 × M3×6 for the clamp tabs. The M3×6 and M3×10 screws cut their own thread in the plastic.

Sizes differ between sellers. Measure these before printing:

| Measure | Fits | Parameter | Parts that change |
|---|---|---|---|
| relay module | up to 53 × 42 mm, 26 mm tall with its plugs | `rm_l`, `rm_w`, `rm_h` | `relay_box`, `relay_lid` |
| HC-05 board | 38 × 16.5 mm | `hc_l`, `hc_w` | `hub_base` |
| barrel-jack adapter | 13.5 mm hole | `jack_d` | `hub_base` |
| display board | up to 27.8 × 28 mm | `oled_w`, `oled_h` | `hub_lid` |
| mains lead | 7 mm thick | `cord_d` | `cord_clamp` (one on plate 1, one on plate 3) |

To change a size, open `cad/hearth_parts.f3d` in Fusion, edit the value under Modify > Change
Parameters, then run `cad/fusion/hearth_parts.py` from Utilities > Scripts and Add-Ins. It rebuilds
the parts and writes the STL, STEP and Fusion files again.
