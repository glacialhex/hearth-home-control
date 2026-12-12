# Hearth ESP32 bridge

An ESP32 that takes the HM-10's place on the board and does two things at once:

- **Apple Home.** It shows the lamp, plug, door, temperature and any extra sensors as HomeKit
  accessories over Wi-Fi, using [HomeSpan](https://github.com/HomeSpan/HomeSpan). Home, Siri
  and automations can then switch the board without the phone nearby.
- **The Hearth app.** It advertises the Nordic UART Service, the same kind of Bluetooth LE
  serial link the app already supports. The app connects to "Hearth Bridge" exactly as it
  would to an HM-10.

It needs no Raspberry Pi or computer left running, unlike the
[Homebridge plugin](../homebridge/). Use one or the other, not both, or every accessory
shows up twice in Home.

## Wiring

Remove the HM-10 first: only one device can drive PE4. Both chips use 3.3 V logic, so the
wires go straight across.

| ESP32 DevKit pin | LaunchPad pin | |
|---|---|---|
| GPIO16, labelled **RX2** | PE5 (U5Tx), **J1 pin 6** | board → bridge |
| GPIO17, labelled **TX2** | PE4 (U5Rx), **J1 pin 5** | bridge → board |
| GND | GND, e.g. **J2 pin 1** | |

Power the ESP32 from its own USB cable, or from the same 5 V pin the HM-10's VCC used,
into the DevKit's 5V / VIN pin.

| Board | PlatformIO env | Status light |
|---|---|---|
| ESP32 DevKit (ESP32-D0WD) | `esp32dev` | blue LED on GPIO2 |
| ESP32-S3 DevKitC-1 | `esp32s3` | RGB LED on GPIO48 (v1.0). On a v1.1 board it's on GPIO38: change `STATUS_PIXEL_PIN` in `platformio.ini`. |

The pins are build flags in `platformio.ini` (`BOARD_RX_PIN`, `BOARD_TX_PIN`), so any free
GPIO pair works.

## Build and flash

```bash
brew install platformio
```

```bash
cd bridge && pio run -e esp32dev -t upload && pio device monitor
```

Use `-e esp32s3` for the S3. The first build downloads the ESP32 toolchain (a few minutes).
HomeSpan 2 needs Arduino-ESP32 3.x, so `platformio.ini` uses the community
[pioarduino](https://github.com/pioarduino/platform-espressif32) platform, which provides
it.

## First setup

Nothing secret is compiled in. In the serial monitor (115200 baud):

1. Type `W` and pick your Wi-Fi network and password. The bridge restarts and joins it.
2. Type `S` and set your own 8-digit setup code. Do this before pairing: HomeSpan starts
   with a published default code, `466-37-726`, which anyone could use.
3. In the Home app: **Add Accessory → More options → Hearth Bridge**, then enter your code.

**No computer?** Use the setup access point from the BOOT button instead:

1. Hold BOOT for 3 s, until the light flashes quickly. Don't hold it for 10 s: that erases
   everything.
2. Press BOOT twice briefly, until the light blinks three times.
3. Hold BOOT for 3 s again.
4. Join the `HomeSpan-Setup` network (password `homespan`) and enter your Wi-Fi details and
   setup code on the page that opens.

The access point closes after 5 minutes.

## Using it

- Accessories: Lamp, Plug, Door, Temperature, plus Motion, Light Level, Gas and Door Latch
  once the board first reports them. Extras are remembered in flash, so they keep their
  rooms and automations across restarts.
- A change made in Home is sent to the board at once.
  - If the board refuses it (`ERR`), or doesn't answer within 3 s, Home flips back.
  - The latch refuses to lock while the door is open.
- If the board stops talking for 5 s:
  - the sensors show a fault and the latch shows "unknown";
  - switching anything shows **No Response**.
- Changes made from the app or the board's buttons show up in Home too.
- Type `@h` in the serial monitor to see what the board last reported and how many phones
  are connected.

## The phone link

The bridge passes every line from the board to the phone, and every line from the phone to
the board, so the app works as it does with an HM-10. Like an HM-10, the link needs no
pairing: any phone in Bluetooth range can connect while no other phone is connected. If
you only want Home, build without the phone link:

```bash
PLATFORMIO_BUILD_FLAGS=-DBRIDGE_NO_BLE pio run -e esp32dev -t upload
```

## How it works

- `lib/hearth/` reads the board's protocol with no hardware involved: line framing, board
  state, and tracking which commands got their `ACK`. It's unit-tested on the computer:

  ```bash
  pio test -e native
  ```

- `src/main.cpp` sets up the HomeSpan accessories and the BLE service, and runs two tasks:
  - a small relay task that owns the board's UART and passes lines between the board and
    the phone;
  - the main loop, which turns board lines into HomeKit values.

  HomeSpan pauses its loop while you type `W` or use the setup access point. The phone
  link keeps working through that.

**Status:** builds without warnings for both boards. On the ESP32 it uses 22 % of RAM and
86 % of the app partition; on the S3, 21 % and 81 %.

On a real ESP32 DevKit (Dec 12) it boots, and HomeSpan validates every accessory with no
warnings. Not yet tested: talking to the board over UART5, Apple Home pairing, and the
phone link.
