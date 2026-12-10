# CSE322 Home Appliances Control

Bluetooth-controlled home appliances on the TM4C123GH6PM LaunchPad (EK-TM4C123GXL):
a 220 V lamp and a power plug switched from a phone app over an HC-05, a magnetic door
switch, and an LM35 temperature sensor with an alarm limit.

| Folder | What is in it |
|---|---|
| `firmware/` | Register-level C firmware (no TivaWare), GCC Makefile, linker script |
| `tools/serial_console.py` | Talk to the board like the app does, plus a protocol self-test |
| `docs/wiring.html` | Interactive wiring guide (low-voltage, 220 V, pin table, extras) |
| `cad/` | Parametric Blender script, STL files, `.blend`, preview render |
| `app/` | *(not started)* the mobile app |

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

## Protocol

ASCII lines ending in `\n`, 9600 baud on the HC-05. `\r` is ignored and commands are
case-insensitive.

| Direction | Message | Meaning |
|---|---|---|
| app → board | `LAMP:1` / `LAMP:0` | lamp relay on / off |
| app → board | `PLUG:1` / `PLUG:0` | plug relay on / off |
| app → board | `LIMIT:30` | temperature limit in °C (whole number, −999…999) |
| app → board | `STATUS?` | ask for the full state |
| board → app | `TEMP:27.5` | every second (mean of 10 samples, each 64× hardware-averaged) |
| board → app | `DOOR:OPEN` / `DOOR:CLOSED` | on every (debounced) door change |
| board → app | `ALARM:1` / `ALARM:0` | temperature crosses above the limit / back to it or below |
| board → app | `ACK:<command>` | echo of every accepted command |
| board → app | `ERR:<command>` | command not understood |

**`STATUS?` reply format (our choice; the spec does not define it, so confirm it with the TA):**

```
ACK:STATUS?
LAMP:1
PLUG:0
DOOR:CLOSED
TEMP:27.5
ALARM:0
LIMIT:30
MOTION:0          <- only when FEATURE_PIR is on
```

It reuses the normal message forms so the app needs one parser. The app should add a
door-log entry only when `DOOR:` *changes*, so a status reply does not log a fake event.

Extra board → app lines: `LAMP:x` / `PLUG:x` after SW1/SW2 on the LaunchPad toggles a relay,
and `MOTION:1` / `MOTION:0` from the PIR sensor. Lines starting with `#` are diagnostics,
sent on USB only.

## Build and flash (macOS)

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
`UART0_Handler` and `UART1_Handler` in its vector table.

## Test over USB (no Bluetooth or app needed)

Everything the board sends also goes to the LaunchPad's USB serial port (115200 baud), and it
accepts commands from there too.

```bash
python3 tools/serial_console.py --test
```

```bash
python3 tools/serial_console.py
```

The first runs a 21-check protocol test; the second is an interactive console. Through a paired
HC-05: `--port /dev/cu.HC-05 --baud 9600` (Windows: `--port COM5`, needs `pip install pyserial`).

**Verified on the real board (Dec 10, no parts connected):** flashing, 1 s `TEMP` reports,
every command and ACK, `STATUS?`, `ERR`, CRLF and lower-case input, alarm set/clear when the
limit changes, and the limit surviving a reset (EEPROM). **Not yet verified:** the HC-05 link,
relays, door switch and real temperatures. With PE3 unconnected the ADC floats, so `TEMP`
wanders around 28-30 °C and the alarm toggles at the default 30 °C limit until the LM35 is wired.

## Settings (`firmware/src/config.h`)

| Setting | Default | Change it when |
|---|---|---|
| `RELAY_ACTIVE_LOW` | `1` (open-drain, LOW = on) | a relay is on when the app says off → `0` |
| `DOOR_CLOSED_LEVEL` | `0` | the app shows OPEN with the door closed → `1` |
| `TEMP_OFFSET_TENTHS` | `0` | the LM35 reads high/low against a thermometer |
| `TEMP_LIMIT_DEFAULT` | `30` | limit used before the app sends one |
| `FEATURE_*` | all on | turn extras off; each is safe with nothing connected |

## Firmware features beyond the spec (bonus)

- Interrupt-driven UARTs with ring buffers, so 9600 baud never blocks the main loop.
- Door switch on a GPIO edge interrupt with 30 ms debounce, plus a 250 ms safety re-check.
- Temperature limit stored in the TM4C123's internal EEPROM.
- Watchdog timer resets the board if the loop ever hangs (2 s).
- On-board RGB LED: blue = lamp relay, green = plug relay, red = alarm.
- On-board buttons: SW1 toggles the lamp, SW2 toggles the plug (and tells the app).
- PIR motion sensor on PA5 (`MOTION:1/0`) and an active buzzer on PA6 (beeps while the alarm is on,
  chirps on every door change).
- Relays switch off before the pins become outputs, so nothing clicks at reset.

## 3D-printed parts (`cad/`)

Generated by `cad/make_parts.py`. Edit the PARAMETERS block, then run:

```bash
/Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup -P cad/make_parts.py
```

| STL | Size (mm) | Print notes |
|---|---|---|
| `launchpad_tray` | 74 × 84 × 19 | as is; 12 mm under the board for the header pins; USB edge left open; window and zip-tie slots for the cables |
| `relay_box` | 91 × 67 × 30 | as is; mains cables out the back (two 8 mm holes), low-voltage wires out the front slot |
| `relay_box_lid` | 69 × 67 × 5 | text side down; 4 × M3 × 10 screws into the box |
| `hc05_cradle` | 20 × 50 × 8 | as is; module slides in from the open end |
| `lm35_cap` | 30 × 16 × 24 | as is; drill a 7 mm hole in the panel under it for the wires |
| `door_frame` + `door_leaf` | 96 × 28 × 105 | frame as is, leaf flat on its back; hinge pin = 1.75 mm filament; sensor on the wide right post, magnet on the door |
| `cable_channel` + `_lid` | 100 long | print several; lid legs up |
| `cable_saddle` | 10 × 30 × 7 | for bundles up to 10 mm |

PLA or PETG, 0.2 mm layers, 3 walls, 20 % infill; PETG for the relay box. Relay module, HC-05
and door-switch sizes vary between sellers: measure yours and update the PARAMETERS block
(values marked MEASURE) before printing.
