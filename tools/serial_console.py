#!/usr/bin/env python3
"""
serial_console.py - talk to the board like the phone app does.

Works with the LaunchPad USB port (115200) or a paired HC-05 serial port (9600).

  python3 tools/serial_console.py                 # auto-find the LaunchPad, interactive
  python3 tools/serial_console.py --test          # run the protocol self-test
  python3 tools/serial_console.py --port COM3     # Windows (needs: pip install pyserial)
  python3 tools/serial_console.py --port /dev/cu.HC-05 --baud 9600   # over Bluetooth

Uses pyserial when it is installed; on macOS/Linux it falls back to plain termios.
"""
import argparse
import glob
import os
import select
import sys
import threading
import time

try:
    import serial  # type: ignore
except ImportError:
    serial = None


class Port:
    """Minimal serial port: pyserial if available, else POSIX termios."""

    def __init__(self, path, baud):
        self.path = path
        if serial is not None:
            self.s = serial.Serial(path, baud, timeout=0.05)
            self.fd = None
        else:
            import termios
            import tty
            self.s = None
            self.fd = os.open(path, os.O_RDWR | os.O_NOCTTY | os.O_NONBLOCK)
            tty.setraw(self.fd)
            attrs = termios.tcgetattr(self.fd)
            speed = getattr(termios, f"B{baud}")
            attrs[4] = attrs[5] = speed
            attrs[2] |= termios.CLOCAL | termios.CREAD
            termios.tcsetattr(self.fd, termios.TCSANOW, attrs)
            termios.tcflush(self.fd, termios.TCIOFLUSH)

    def write(self, data: bytes):
        if self.s:
            self.s.write(data)
        else:
            os.write(self.fd, data)

    def read(self, timeout=0.05) -> bytes:
        if self.s:
            return self.s.read(256)
        r, _, _ = select.select([self.fd], [], [], timeout)
        if not r:
            return b""
        try:
            return os.read(self.fd, 256)
        except BlockingIOError:
            return b""


def find_port():
    pats = ["/dev/cu.usbmodem*", "/dev/ttyACM*"]
    for p in pats:
        hits = sorted(glob.glob(p))
        if hits:
            return hits[0]
    if serial is not None:
        from serial.tools import list_ports  # type: ignore
        for info in list_ports.comports():
            if (info.vid, info.pid) == (0x1CBE, 0x00FD):
                return info.device
    return None


class Lines:
    """Collects incoming text into lines."""

    def __init__(self, port):
        self.port = port
        self.buf = b""

    def read_lines(self, seconds):
        out, end = [], time.time() + seconds
        while time.time() < end:
            self.buf += self.port.read()
            while b"\n" in self.buf:
                line, self.buf = self.buf.split(b"\n", 1)
                text = line.decode(errors="replace").strip()
                if text:
                    out.append(text)
        return out

    def send(self, cmd):
        self.port.write((cmd + "\n").encode())


def self_test(port):
    lines = Lines(port)
    results = []

    def check(name, ok, detail=""):
        results.append(ok)
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}{(' - ' + detail) if detail else ''}")

    print("Listening for 2.5 s ...")
    got = lines.read_lines(2.5)
    temps = [l for l in got if l.startswith("TEMP:")]
    check("TEMP line about once per second", 2 <= len(temps) <= 3, f"{temps}")
    if temps:
        val = temps[-1][5:]
        check("TEMP format has one decimal", "." in val and len(val.split(".")[1]) == 1, val)

    def roundtrip(cmd, expect, wait=0.6):
        lines.send(cmd)
        got = [l for l in lines.read_lines(wait) if not l.startswith("TEMP:")]
        check(f"{cmd!r} -> {expect!r}", expect in got, f"got {got}")
        return got

    st = roundtrip("STATUS?", "ACK:STATUS?", 1.2)
    for key in ("LAMP:", "PLUG:", "DOOR:", "ALARM:", "LIMIT:"):
        check(f"STATUS? reply has {key}", any(l.startswith(key) for l in st))
    roundtrip("LAMP:1", "ACK:LAMP:1")
    roundtrip("PLUG:1", "ACK:PLUG:1")
    st = roundtrip("STATUS?", "LAMP:1", 1.2)
    check("STATUS? shows PLUG:1", "PLUG:1" in st)
    roundtrip("LAMP:0", "ACK:LAMP:0")
    roundtrip("PLUG:0", "ACK:PLUG:0")

    # Alarm: a limit far below room temperature must raise ALARM:1, far above must clear it.
    # ALARM: is sent only when it changes, so start from a known "off": with no LM35 on PE3
    # the reading drifts and can already be above the usual 30 degC limit.
    lines.send("LIMIT:500")
    lines.read_lines(1.0)
    got = roundtrip("LIMIT:-50", "ACK:LIMIT:-50", 1.5)
    check("LIMIT below temperature -> ALARM:1", "ALARM:1" in got, f"got {got}")
    got = roundtrip("LIMIT:500", "ACK:LIMIT:500", 1.5)
    check("LIMIT above temperature -> ALARM:0", "ALARM:0" in got, f"got {got}")
    roundtrip("LIMIT:30", "ACK:LIMIT:30")

    lines.port.write(b"lamp:1\r\n")       # lower case + CRLF, as some phone apps send
    got = lines.read_lines(0.6)
    check("CRLF + lower case accepted", "ACK:LAMP:1" in got, f"got {got}")
    lines.send("LAMP:0")
    lines.read_lines(0.4)
    roundtrip("HELLO", "ERR:HELLO")

    # Firmware 1.1 extras. The USB link has extras on; EXT:0 shows what a spec-only
    # link (the HC-05 by default) receives.
    st = roundtrip("STATUS?", "ACK:STATUS?", 1.2)
    fw = [l for l in st if l.startswith("FW:")]
    check("STATUS? reports the firmware version (extras on)", bool(fw), f"{fw}")
    door_open = "DOOR:OPEN" in st
    roundtrip("EXT:0", "ACK:EXT:0")
    st = roundtrip("STATUS?", "ACK:STATUS?", 1.2)
    extras = [l for l in st if l.split(":")[0] in ("LIMIT", "MOTION", "LOCK", "OLED", "FW", "LIGHT", "GAS")]
    check("EXT:0 -> STATUS? has spec lines only", not extras, f"extra lines {extras}")
    roundtrip("EXT:1", "ACK:EXT:1")
    if door_open:
        roundtrip("LOCK:1", "ERR:LOCK:1")      # never lock while the door is open
    else:
        roundtrip("LOCK:1", "ACK:LOCK:1")
    roundtrip("LOCK:0", "ACK:LOCK:0")

    passed = sum(results)
    print(f"\n{passed}/{len(results)} checks passed")
    return passed == len(results)


def interactive(port):
    lines = Lines(port)
    stop = False

    def reader():
        while not stop:
            for l in lines.read_lines(0.2):
                print(f"\r<- {l}\n> ", end="", flush=True)

    threading.Thread(target=reader, daemon=True).start()
    print("Type commands (LAMP:1, PLUG:0, LIMIT:30, STATUS?). Ctrl-C to quit.")
    try:
        while True:
            cmd = input("> ").strip()
            if cmd:
                lines.send(cmd)
    except (KeyboardInterrupt, EOFError):
        stop = True
        print()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--port", help="serial port (default: auto-detect the LaunchPad)")
    ap.add_argument("--baud", type=int, default=115200, help="115200 for USB, 9600 for the HC-05")
    ap.add_argument("--test", action="store_true", help="run the protocol self-test and exit")
    args = ap.parse_args()

    path = args.port or find_port()
    if not path:
        sys.exit("No LaunchPad serial port found. Pass --port.")
    print(f"Opening {path} at {args.baud} baud")
    port = Port(path, args.baud)
    if args.test:
        sys.exit(0 if self_test(port) else 1)
    interactive(port)


if __name__ == "__main__":
    main()
