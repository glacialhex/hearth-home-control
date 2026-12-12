# homebridge-hearth

A [Homebridge](https://homebridge.io) plugin that puts the Hearth board in Apple Home. The
LaunchPad plugs into the Homebridge machine (a Raspberry Pi, a Mac, a PC) over its debug USB
cable, and the plugin talks to it with the same text protocol the app uses. The HM-10 and
HC-05 stay free for phones.

| In Home | From the board | When |
|---|---|---|
| Hearth Lamp (light) | `LAMP` | always |
| Hearth Plug (outlet, "in use" follows the relay) | `PLUG` | always |
| Hearth Door (contact sensor) | `DOOR` | always |
| Hearth Temperature | `TEMP` | always |
| Hearth Motion | `MOTION` | once the board reports it |
| Hearth Light Level (percent × 10 lux) | `LIGHT` | once the board reports it |
| Hearth Gas (smoke sensor) | `GASALARM` | once the board reports it |
| Hearth Door Latch (lock) | `LOCK` | once the board reports it |

Extra sensors appear the first time the board reports them and stay, so rooms, names and
automations survive a restart with a part unplugged.

## How it behaves

- A switch in Home sends `LAMP:x`, `PLUG:x` or `LOCK:x` and waits for the board's `ACK`.
- If the board answers `ERR`, Home flips back. For example, the latch won't lock while the
  door is open, so Home shows it unlocked again.
- If the board doesn't answer within 3 s, Home shows an error.
- When the board is unplugged, or sends nothing for 5 s, every accessory shows
  **No Response**. Home never shows stale values as current.
- The plugin keeps retrying the port, waiting longer each time up to 30 s, and picks the
  board up again on its own.
- Changes made from the phone or the buttons show up in Home too, because the board sends
  every `ACK` to every link.

## Install

The plugin isn't on npm. Build a package from this folder and install it into Homebridge.
These steps are for the official Raspberry Pi / Debian package (`/var/lib/homebridge`); on
other setups, install the `.tgz` with `npm install` wherever Homebridge keeps its plugins.

```bash
git clone https://github.com/glacialhex/hearth-home-control.git
```

```bash
cd hearth-home-control/homebridge && PATH=/opt/homebridge/bin:$PATH npm pack
```

```bash
sudo install -d -o homebridge -g homebridge /var/lib/homebridge/local
```

```bash
sudo install -o homebridge -g homebridge -m 644 homebridge-hearth-1.0.0.tgz /var/lib/homebridge/local/
```

```bash
cd /var/lib/homebridge && sudo -u homebridge env PATH=/opt/homebridge/bin:$PATH HOME=/var/lib/homebridge npm install --omit=dev ./local/homebridge-hearth-1.0.0.tgz
```

Then add the platform in the Homebridge UI (Plugins → Hearth Home Control → Settings), or
in `config.json`:

```json
{ "platform": "HearthBoard", "name": "Hearth" }
```

| Setting | Default | |
|---|---|---|
| `port` | found automatically | The serial port, e.g. `/dev/ttyACM0`. Left empty, the plugin looks for the LaunchPad's USB IDs (`1cbe:00fd`). |
| `baudRate` | `115200` | 115200 for the LaunchPad's USB port; 9600 for a USB-serial adapter on the HC-05 or HM-10 lines. |

Restart Homebridge (`sudo hb-service restart`). Then add the Homebridge bridge in the Home
app with the code shown in the Homebridge UI.

The `homebridge` user needs to be in the `dialout` group to open the port. The official
package does that already.

## Security

- Whoever can use the Homebridge UI can switch the plug and open the latch. Create the UI
  admin account as soon as it's installed, with a strong password, and keep port 8581 off
  networks you don't trust.
- `hb-service` starts Homebridge in insecure mode (`-I`) so the UI's Accessories page can
  control things. In that mode, anything on the network that knows the bridge's PIN can too.
  If you don't use that page, turn insecure mode off in the UI's Homebridge settings.

## Use one bridge per board

The [ESP32 bridge](../bridge/) also puts the board in Home. Pick one of the two. With both,
every accessory shows up twice.

## Tests

```bash
npm install && npm test
```

The tests run the plugin's serial code against `tools/board_sim.py`, a simulated board on a
pseudo-terminal. They cover the full status reply, commands and their ACKs, a refused latch,
room events, and a board that freezes and comes back. They need Python 3 and run on Linux
and macOS.
