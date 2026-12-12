#!/usr/bin/env python3
"""
board_sim.py - a stand-in for the TM4C123 board, for testing bridges without hardware.

Opens a pseudo-terminal that behaves like the board's USB serial port running
firmware 1.1: the same lines, the same ACK/ERR rules, a TEMP line every second,
the extra sensor lines once EXT:1 is on. Point a bridge (Homebridge, the serial
console, anything that opens a serial port) at the path it prints.

  python3 tools/board_sim.py                      # prints the port path, e.g. /dev/ttys012
  python3 tools/board_sim.py --link /tmp/hearth   # also make a stable symlink to it
  python3 tools/board_sim.py --light --gas        # enable the optional ADC sensors

While it runs, type on its stdin to play the room:

  door open | door closed     temp 31.5        motion 1 | motion 0
  button lamp | button plug   light 40         gas 55
  quit

Standard library only; macOS and Linux.
"""
import argparse
import os
import pty
import random
import select
import sys
import termios
import time
import tty

FW_VERSION = "1.1.0-sim"
GAS_ALARM_ON, GAS_ALARM_OFF = 40, 30
LIMIT_MIN, LIMIT_MAX = -999, 999


class Board:
    def __init__(self, light, gas, ext):
        self.lamp = False
        self.plug = False
        self.door_open = False
        self.base_tenths = 245  # what "temp" on stdin sets
        self.temp_tenths = 245  # what the board reports: the base plus a small wander
        self.limit = 30
        self.alarm = False
        self.locked = False
        self.motion = False
        self.light = 55 if light else None
        self.gas = 8 if gas else None
        self.gas_alarm = False
        self.ext = ext          # USB link: extras on by default, like the firmware
        self.out = []           # lines waiting to be written
        self.drift = 0.0

    # --- output ---------------------------------------------------------
    def send(self, text, ext_only=False):
        if ext_only and not self.ext:
            return
        self.out.append(text)

    def temp_text(self):
        t = self.temp_tenths
        sign = "-" if t < 0 else ""
        t = abs(t)
        return f"{sign}{t // 10}.{t % 10}"

    def status(self):
        self.send(f"LAMP:{int(self.lamp)}")
        self.send(f"PLUG:{int(self.plug)}")
        self.send(f"DOOR:{'OPEN' if self.door_open else 'CLOSED'}")
        self.send(f"TEMP:{self.temp_text()}")
        self.send(f"ALARM:{int(self.alarm)}")
        if not self.ext:
            return
        self.send(f"LIMIT:{self.limit}")
        self.send(f"MOTION:{int(self.motion)}")
        if self.light is not None:
            self.send(f"LIGHT:{self.light}")
        if self.gas is not None:
            self.send(f"GAS:{self.gas}")
            self.send(f"GASALARM:{int(self.gas_alarm)}")
        self.send(f"LOCK:{int(self.locked)}")
        self.send("OLED:0")
        self.send(f"FW:{FW_VERSION}")

    def evaluate_alarm(self):
        alarm = self.temp_tenths > self.limit * 10
        if alarm != self.alarm:
            self.alarm = alarm
            self.send(f"ALARM:{int(alarm)}")

    # --- commands from the link ------------------------------------------
    @staticmethod
    def is_chatter(cmd):
        return cmd.startswith("ERR")    # never answer an error with an error (USB port)

    def command(self, raw):
        cmd = raw.strip().upper()
        if not cmd or self.is_chatter(cmd):
            return
        extra = False
        ok = True
        if cmd == "LAMP:1": self.lamp = True
        elif cmd == "LAMP:0": self.lamp = False
        elif cmd == "PLUG:1": self.plug = True
        elif cmd == "PLUG:0": self.plug = False
        elif cmd.startswith("LIMIT:") and self._int(cmd[6:]) is not None \
                and LIMIT_MIN <= self._int(cmd[6:]) <= LIMIT_MAX:
            self.limit = self._int(cmd[6:])
        elif cmd == "STATUS?": pass
        elif cmd in ("EXT:1", "EXT:0"):
            self.ext = cmd == "EXT:1"
            extra = True
        elif cmd == "LOCK:1" and not self.door_open:
            self.locked = True
            extra = True
        elif cmd == "LOCK:0":
            self.locked = False
            extra = True
        else:
            ok = False

        if not ok:
            self.send(f"ERR:{cmd}")
            return
        if extra:
            # The firmware sends extra ACKs to links with extras on, and to the sender
            # even if it just turned them off. With one link that is simply: always.
            self.out.append(f"ACK:{cmd}")
            if cmd.startswith("LOCK:"):
                self.send(f"LOCK:{int(self.locked)}", ext_only=True)
            return
        self.send(f"ACK:{cmd}")
        if cmd == "STATUS?":
            self.status()
        if cmd.startswith("LIMIT:"):
            self.evaluate_alarm()

    @staticmethod
    def _int(text):
        try:
            return int(text)
        except ValueError:
            return None

    # --- the room, driven from stdin --------------------------------------
    def room(self, line):
        parts = line.strip().lower().split()
        if not parts:
            return True
        word, arg = parts[0], (parts[1] if len(parts) > 1 else "")
        if word == "quit":
            return False
        if word == "door" and arg in ("open", "closed"):
            open_ = arg == "open"
            if open_ != self.door_open:
                self.door_open = open_
                if open_ and self.locked:
                    self.locked = False     # a real latch would stop it; the sim just pops it
                    self.send("LOCK:0", ext_only=True)
                self.send(f"DOOR:{'OPEN' if open_ else 'CLOSED'}")
        elif word == "temp":
            self.base_tenths = self.temp_tenths = round(float(arg) * 10)
            self.drift = 0.0
        elif word == "motion" and arg in ("0", "1"):
            if self.motion != (arg == "1"):
                self.motion = arg == "1"
                self.send(f"MOTION:{arg}", ext_only=True)
        elif word == "button" and arg in ("lamp", "plug"):
            setattr(self, arg, not getattr(self, arg))
            self.send(f"{arg.upper()}:{int(getattr(self, arg))}", ext_only=True)
        elif word == "light" and self.light is not None:
            self.light = max(0, min(100, int(arg)))
        elif word == "gas" and self.gas is not None:
            self.gas = max(0, min(100, int(arg)))
        else:
            print(f"? {line.strip()}", file=sys.stderr)
        return True

    def every_second(self):
        # A slow wander of up to 0.3 degrees, so charts and HomeKit see a living sensor.
        self.drift = max(-3.0, min(3.0, self.drift + random.uniform(-0.6, 0.6)))
        self.temp_tenths = self.base_tenths + round(self.drift)
        self.send(f"TEMP:{self.temp_text()}")
        self.evaluate_alarm()

    def every_two_seconds(self):
        if self.light is not None:
            self.send(f"LIGHT:{self.light}", ext_only=True)
        if self.gas is not None:
            self.send(f"GAS:{self.gas}", ext_only=True)
            alarm = self.gas >= GAS_ALARM_ON or (self.gas_alarm and self.gas >= GAS_ALARM_OFF)
            if alarm != self.gas_alarm:
                self.gas_alarm = alarm
                self.send(f"GASALARM:{int(alarm)}", ext_only=True)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--link", help="also create this symlink to the port")
    ap.add_argument("--light", action="store_true", help="enable the light sensor (LIGHT:n)")
    ap.add_argument("--gas", action="store_true", help="enable the gas sensor (GAS:n, GASALARM:n)")
    ap.add_argument("--no-ext", action="store_true", help="start with extras off, like the HC-05 link")
    ap.add_argument("--quiet", action="store_true", help="don't echo traffic to stderr")
    args = ap.parse_args()

    master, slave = pty.openpty()
    tty.setraw(slave)
    attrs = termios.tcgetattr(slave)
    attrs[3] &= ~termios.ECHO
    termios.tcsetattr(slave, termios.TCSANOW, attrs)
    path = os.ttyname(slave)
    if args.link:
        try:
            os.unlink(args.link)
        except FileNotFoundError:
            pass
        os.symlink(path, args.link)
    print(path, flush=True)

    board = Board(args.light, args.gas, ext=not args.no_ext)
    buf = b""
    room_buf = b""
    stdin_fd = sys.stdin.fileno()
    next_1s = time.monotonic() + 1
    next_2s = time.monotonic() + 2
    stdin_open = True
    try:
        while True:
            fds = [master] + ([stdin_fd] if stdin_open else [])
            ready, _, _ = select.select(fds, [], [], 0.05)
            if master in ready:
                try:
                    data = os.read(master, 1024)
                except OSError:
                    data = b""
                buf += data
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    text = line.decode(errors="replace").replace("\r", "")
                    if not args.quiet and text.strip():
                        print(f"<- {text}", file=sys.stderr)
                    board.command(text)
            if stdin_open and stdin_fd in ready:
                # Read the fd directly: a buffered readline() would sit on a second line
                # that arrived in the same chunk until more input came.
                data = os.read(stdin_fd, 1024)
                if not data:
                    stdin_open = False      # stdin closed: keep running headless
                room_buf += data
                quit_ = False
                while b"\n" in room_buf:
                    line, room_buf = room_buf.split(b"\n", 1)
                    if not board.room(line.decode(errors="replace")):
                        quit_ = True
                if quit_:
                    break
            now = time.monotonic()
            if now >= next_1s:
                next_1s += 1
                board.every_second()
            if now >= next_2s:
                next_2s += 2
                board.every_two_seconds()
            while board.out:
                text = board.out.pop(0)
                if not args.quiet and not text.startswith("TEMP:"):
                    print(f"-> {text}", file=sys.stderr)
                try:
                    os.write(master, (text + "\r\n").encode())
                except OSError:
                    pass
    except KeyboardInterrupt:
        pass
    finally:
        if args.link:
            try:
                os.unlink(args.link)
            except FileNotFoundError:
                pass


if __name__ == "__main__":
    main()
