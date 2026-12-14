"""
hearth_parts.py - the 3D-printed parts of the CSE322 home-control panel, for Autodesk Fusion.

Run it from Fusion (Utilities > Scripts and Add-Ins) with a design open. It
  1. creates any missing user parameter (Modify > Change Parameters lists them all),
  2. deletes the parts it made before and rebuilds them from the parameters' current values,
  3. writes cad/stl/*.stl, cad/hearth_parts.step and cad/hearth_parts.f3d.
To change a fit: edit the parameter in Fusion, then run the script again.

All lengths below are millimetres (Fusion's API works in centimetres; mm() converts).
Every part is modelled in the position it prints in: flat side on z = 0, no supports.
"""
import math
import os

import adsk.core
import adsk.fusion

try:
    OUT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
except NameError:
    OUT = globals().get("HEARTH_OUT", "")

# name: (value in mm, what it is)
PARAMS = {
    # general
    "clr": (0.4, "printing clearance per side"),
    "wall": (2.4, "outer walls of the boxes"),
    "m3_clear": (3.4, "through hole for an M3 screw"),
    "m3_pilot": (2.6, "hole an M3 screw cuts its own thread in"),
    # LaunchPad: TI SPMU296, figures 4-1 and 4-2
    "lp_w": (50.8, "LaunchPad width"),
    "lp_l": (66.04, "LaunchPad length"),
    "lp_t": (1.6, "LaunchPad board thickness"),
    "lp_under": (12.0, "space under the LaunchPad for its bottom headers"),
    # perfboards
    "pb_w": (50.0, "perfboard width"),
    "pb_l": (70.0, "perfboard length"),
    "pb_t": (1.6, "perfboard thickness"),
    "pb_under": (5.0, "space under the perfboards for solder joints"),
    # hub
    "hub_depth": (39.0, "hub floor to the underside of its lid"),
    "hub_row": (38.0, "height of the row under the boards"),
    "btn_h": (2.5, "top of the LaunchPad's buttons above its board (MEASURE)"),
    # modules in the hub
    "hc_w": (16.5, "HC-05 board width (MEASURE)"),
    "hc_l": (38.0, "HC-05 board length (MEASURE)"),
    "jack_d": (13.5, "hole for the barrel-jack adapter (MEASURE)"),
    "oled_w": (28.2, "pocket for the display board, width"),
    "oled_h": (28.4, "pocket for the display board, height"),
    "oled_win_y": (12.0, "display board's header edge to the middle of the picture"),
    "mq_can_d": (21.0, "hole for the MQ-2's metal can"),
    "mq_w": (22.4, "MQ-2 board width"),
    "ldr_w": (14.4, "light sensor board width"),
    # relay box
    "rm_l": (53.0, "relay module, longest that fits along the relays (MEASURE)"),
    "rm_w": (42.0, "relay module, widest that fits across (MEASURE)"),
    "rm_h": (34.0, "relay box floor to the underside of its lid"),
    "mains_hole": (5.6, "hole for each 220 V wire"),
    # motion sensor (HC-SR501)
    "pir_lens": (24.0, "hole for the motion sensor's lens"),
    "pir_w": (32.6, "motion sensor board length"),
    "pir_h": (24.6, "motion sensor board width"),
    "pir_base": (3.0, "thickness of the lens's square foot"),
    "pir_depth": (27.0, "space behind the motion sensor board for parts and plugs"),
    # LM35
    "lm_in": (11.0, "inside diameter of the LM35 cap"),
    # door
    "door_w": (56.0, "door opening width"),
    "door_h": (92.0, "door opening height"),
    "pin_d": (2.3, "hinge pin hole, for 1.75 mm filament"),
    # SG90 servo
    "sv_l": (23.2, "servo body length"),
    "sv_w": (12.7, "servo body width"),
    "sv_tab_z": (15.9, "servo bottom to the underside of its ears"),
    "sv_holes": (27.8, "servo ear hole spacing"),
    "sv_shaft": (6.1, "servo shaft to the near end of its body"),
    "sv_horn_z": (11.0, "underside of the ears to the underside of the horn"),
    # cables
    "ch_w": (12.0, "cable channel, inside width"),
    "ch_h": (10.0, "cable channel, inside height"),
    "cord_d": (7.0, "mains lead diameter (MEASURE)"),
}

P = {}
tbm = None
BOX = adsk.core.OrientedBoundingBox3D


def mm(v):
    return v / 10.0


def pt(x, y, z):
    return adsk.core.Point3D.create(mm(x), mm(y), mm(z))


# ------------------------------------------------------------------ solids
def box(x0, x1, y0, y1, z0, z1):
    b = BOX.create(pt((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2),
                   adsk.core.Vector3D.create(1, 0, 0), adsk.core.Vector3D.create(0, 1, 0),
                   mm(abs(x1 - x0)), mm(abs(y1 - y0)), mm(abs(z1 - z0)))
    return tbm.createBox(b)


def tilted(cx, cy, cz, sx, sy, sz, axis, deg):
    """Box of size sx, sy, sz centred on (cx, cy, cz), turned about 'axis' by deg."""
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    V = adsk.core.Vector3D.create
    ux, uy = {"X": (V(1, 0, 0), V(0, c, s)), "Y": (V(c, 0, -s), V(0, 1, 0)), "Z": (V(c, s, 0), V(-s, c, 0))}[axis]
    return tbm.createBox(BOX.create(pt(cx, cy, cz), ux, uy, mm(sx), mm(sy), mm(sz)))


def cyl(r, a0, a1, u, v, axis="Z", r2=None):
    """Cylinder (or cone) from a0 to a1 along axis. (u, v) is (x, y), (y, z) or (x, z) for Z, X, Y."""
    p = {"Z": lambda a: pt(u, v, a), "X": lambda a: pt(a, u, v), "Y": lambda a: pt(u, a, v)}[axis]
    return tbm.createCylinderOrCone(p(a0), mm(r), p(a1), mm(r if r2 is None else r2))


def add(t, *others):
    for o in others:
        if not tbm.booleanOperation(t, o, adsk.fusion.BooleanTypes.UnionBooleanType):
            raise RuntimeError("union failed")
    return t


def cut(t, *others):
    for o in others:
        if not tbm.booleanOperation(t, o, adsk.fusion.BooleanTypes.DifferenceBooleanType):
            raise RuntimeError("cut failed")
    return t


def rbox(x0, x1, y0, y1, z0, z1, r):
    """Box with rounded vertical edges."""
    t = box(x0 + r, x1 - r, y0, y1, z0, z1)
    add(t, box(x0, x1, y0 + r, y1 - r, z0, z1))
    for x in (x0 + r, x1 - r):
        for y in (y0 + r, y1 - r):
            add(t, cyl(r, z0, z1, x, y))
    return t


def slot(x0, x1, y0, y1, z0, z1):
    """Vertical slot with round ends along its longer side."""
    return rbox(x0, x1, y0, y1, z0, z1, min(x1 - x0, y1 - y0) / 2 - 0.01)


def boss(x, y, z0, z1, r=3.6, pilot=None, deep=None):
    """Post and the hole for it: returns (post, hole)."""
    deep = (z1 - z0) if deep is None else deep
    return cyl(r, z0, z1, x, y), cyl((pilot or P["m3_pilot"]) / 2, z1 - deep, z1 + 1, x, y)


# ------------------------------------------------------------------ hub
def hub_plan():
    """Positions shared by the hub's base and lid, from the inside lower-left corner."""
    h = {}
    c = P["clr"]
    h["lp_x"] = 9.0                                        # boards: lower-left corner, with clearance
    h["a_x"] = h["lp_x"] + P["lp_w"] + 2 * c + 12.0
    h["b_x"] = h["a_x"] + P["pb_w"] + 2 * c + 10.0
    h["y"] = P["hub_row"]
    h["iw"] = h["b_x"] + P["pb_w"] + 2 * c + 9.0
    h["ih"] = h["y"] + P["pb_l"] + 2 * c + 2.5
    h["lp_y"] = h["ih"] - 2.5 - P["lp_l"] - 2 * c          # USB edge close to the top wall
    e = 3.2
    mid = (h["a_x"] + h["b_x"] - 10.0 + 10.0 / 2) / 2
    h["lid_screws"] = [(e, e), (h["iw"] - e, e), (e, h["ih"] - e), (h["iw"] - e, h["ih"] - e),
                       (h["a_x"] - 6.0, h["ih"] - e), (h["a_x"] - 6.0, e)]
    h["panel_bolts"] = [(x, y) for x in (h["a_x"] - 6.0, h["b_x"] - 5.0) for y in (24.0, h["ih"] - 14.0)]
    h["oled_c"] = (h["iw"] / 2, 19.0)
    h["ldr_c"] = (30.0, 18.5)
    h["mq_c"] = (h["iw"] - 44.0, 22.0)
    return h


def hub_base():
    h, w, c = hub_plan(), P["wall"], P["clr"]
    iw, ih, fl, top = h["iw"], h["ih"], 3.0, 3.0 + P["hub_depth"]
    t = rbox(-w, iw + w, -w, ih + w, 0, top, 5.0)
    cut(t, rbox(0, iw, 0, ih, fl, top + 1, 2.6))
    holes = []

    # LaunchPad: four corner ledges with stops, two ribs, a lip at the USB end, a clamp post at the other
    x0, y0 = h["lp_x"], h["lp_y"]
    x1, y1 = x0 + P["lp_w"] + 2 * c, y0 + P["lp_l"] + 2 * c
    z = fl + P["lp_under"]
    for cx, sx in ((x0, 1), (x1, -1)):
        for cy, sy in ((y0, 1), (y1, -1)):
            add(t, box(min(cx - sx * 2, cx + sx * 6.5), max(cx - sx * 2, cx + sx * 6.5),
                       min(cy, cy + sy * 7), max(cy, cy + sy * 7), fl - 0.5, z))
            add(t, box(min(cx - sx * 2, cx), max(cx - sx * 2, cx), min(cy, cy + sy * 10), max(cy, cy + sy * 10),
                       fl - 0.5, z + P["lp_t"] + 1.4))
    for x in (x0 + 12.5, x1 - 12.5):
        add(t, box(x - 1.2, x + 1.2, y0 + 16, y1 - 22, fl - 0.5, z))
    post, hole = boss((x0 + x1) / 2, y0 - 4.2, fl - 0.5, z + P["lp_t"] - 0.1, 3.9, deep=10)
    add(t, post, box((x0 + x1) / 2 - 8, (x0 + x1) / 2 + 8, y0 - 2, y0, fl - 0.5, z + P["lp_t"] - 0.1),
        box((x0 + x1) / 2 - 8, (x0 + x1) / 2 + 8, y0 - 0.1, y0 + 3, fl - 0.5, z))
    holes.append(hole)
    # the USB end slides under a lip, over the only part of that edge with nothing soldered near it
    xa, xb, zl = x0 + c + 33.5, x0 + c + 40.0, z + P["lp_t"] + 0.3
    lip = box(xa, xb, y1 - 2.6, ih + 0.5, zl, zl + 6.0)
    cut(lip, tilted((xa + xb) / 2, y1 - 2.6, zl, 12, 4.1, 4.1, "X", 45))
    add(t, box(xa, xb, y1 + 0.1, ih + 0.5, fl - 0.5, zl + 6.0), lip)

    # two 5 x 7 cm perfboards: rails along the long sides, stops at the corners, two clamp posts each
    z = fl + P["pb_under"]
    for bx in (h["a_x"], h["b_x"]):
        by = h["y"]
        ex, ey = bx + P["pb_w"] + 2 * c, by + P["pb_l"] + 2 * c
        for x in (bx, ex - 3.0):
            add(t, box(x, x + 3.0, by, ey, fl - 0.5, z))
        for cx, sx in ((bx, 1), (ex, -1)):
            for cy, sy in ((by, 1), (ey, -1)):
                add(t, box(min(cx - sx * 1.8, cx), max(cx - sx * 1.8, cx), min(cy, cy + sy * 8), max(cy, cy + sy * 8),
                           fl - 0.5, z + P["pb_t"] + 1.2))
            add(t, box(min(cx - sx * 1.8, cx + sx * 8), max(cx - sx * 1.8, cx + sx * 8), by - 1.8, by, fl - 0.5, z + P["pb_t"] + 1.2))
        for x in (bx - 4.2, ex + 4.2):
            post, hole = boss(x, by + P["pb_l"] / 2, fl - 0.5, z + P["pb_t"] - 0.1, 3.9, deep=6.5)
            add(t, post)
            holes.append(hole)

    # HC-05: two rails, an end stop and a cable-tie tunnel
    hx, hy = 8.0, 10.0
    L, W = P["hc_l"], P["hc_w"]
    for y in (hy, hy + W - 2.5):
        add(t, box(hx, hx + L, y, y + 2.5, fl - 0.5, fl + 3.0))
    add(t, box(hx + L, hx + L + 2, hy, hy + W, fl - 0.5, fl + 5.5))
    for y in (hy - 2.0, hy + W):
        add(t, box(hx + 8, hx + L + 2, y, y + 2.0, fl - 0.5, fl + 5.0))
        cut(t, box(hx + 20, hx + 24, y - 2, y + 4, fl - 0.01, fl + 2.2))
    # barrel jack: hole in the right wall, two low rails and a tie tunnel behind it
    jy, jz = 18.0, fl + P["jack_d"] / 2 + 1.5
    holes.append(cyl(P["jack_d"] / 2, iw - 1, iw + w + 1, jy, jz, "X"))
    for y in (jy - 6.5, jy + 4.0):
        add(t, box(iw - 34, iw - 8, y, y + 2.5, fl - 0.5, fl + 2.6))
        cut(t, box(iw - 24, iw - 20, y - 1, y + 4, fl - 0.01, fl + 1.8))

    # lid posts, stepped into the corners
    for x, y in h["lid_screws"]:
        post, hole = boss(x, y, fl - 0.5, top, 3.9, deep=14)
        add(t, post)
        holes.append(hole)
    holes += [cyl(P["m3_clear"] / 2, -1, fl + 1, x, y) for x, y in h["panel_bolts"]]

    # openings: USB for the LaunchPad and the ESP32 (top wall), cables (bottom and side walls), air
    ux = h["lp_x"] + c + 15.7
    uz = fl + P["lp_under"] + P["lp_t"] + 1.3
    holes.append(box(ux - 8, ux + 8, ih - 1, ih + w + 1, uz - 6, uz + 6))
    ex = h["b_x"] + c + P["pb_w"] / 2
    holes.append(box(ex - 14, ex + 14, ih - 1, ih + w + 1, fl + 12, fl + 27))
    for x in (iw * 0.22, iw * 0.5 + 8, iw * 0.76):
        holes.append(box(x - 6, x + 6, -w - 1, 1, fl, fl + 9))
    holes.append(box(-w - 1, 1, ih * 0.30, ih * 0.30 + 12, fl, fl + 9))
    for i in range(6):
        x = h["a_x"] + 6 + i * 8.0
        holes.append(box(x - 1.2, x + 1.2, ih - 1, ih + w + 1, fl + 10, fl + 28))
    cut(t, *holes)
    return t


def hub_lid():
    """Printed face down: z = 0 is the front. Mirrored in x so it lands the right way round on the base."""
    h, w, c = hub_plan(), P["wall"], P["clr"]
    iw, ih, th = h["iw"], h["ih"], 2.6

    def X(x):
        return iw - x                                       # seen from the back, left and right swap

    t = rbox(-w, iw + w, -w, ih + w, 0, th, 5.0)
    # rim that drops inside the walls, broken at the posts
    rim = rbox(c, iw - c, c, ih - c, th - 0.3, th + 3.0, 2.4)
    cut(rim, rbox(c + 1.6, iw - c - 1.6, c + 1.6, ih - c - 1.6, th - 1, th + 4, 1.6))
    cut(rim, *[cyl(5.0, th - 1, th + 4, X(x), y) for x, y in h["lid_screws"]])
    add(t, rim)
    holes = [cyl(P["m3_clear"] / 2, -1, th + 1, X(x), y) for x, y in h["lid_screws"]]

    # display: frame, window, two clamp posts
    ox, oy = X(h["oled_c"][0]), h["oled_c"][1]
    ow, oh = P["oled_w"], P["oled_h"]
    fr = rbox(ox - ow / 2 - 1.6, ox + ow / 2 + 1.6, oy - oh / 2 - 1.6, oy + oh / 2 + 1.6, th - 0.3, th + 2.6, 1.5)
    cut(fr, box(ox - ow / 2, ox + ow / 2, oy - oh / 2, oy + oh / 2, th - 1, th + 4))
    add(t, fr)
    wy = oy + oh / 2 - P["oled_win_y"]                      # header edge is at the top
    holes.append(box(ox - 12.4, ox + 12.4, wy - 7.4, wy + 7.4, -1, th + 1))
    for sx in (-1, 1):
        post, hole = boss(ox + sx * (ow / 2 + 5.2), oy, th - 0.3, th + 3.0, 3.9, deep=4.4)
        add(t, post)
        holes.append(hole)

    # gas sensor: the can pokes through, the board rests on two rails
    gx, gy = X(h["mq_c"][0]), h["mq_c"][1]
    holes.append(slot(gx - P["mq_can_d"] / 2 - 2, gx + P["mq_can_d"] / 2 + 2,
                      gy - P["mq_can_d"] / 2, gy + P["mq_can_d"] / 2, -1, th + 1))
    for sy in (-1, 1):
        y = gy + sy * (P["mq_w"] / 2 + 0.9)
        add(t, box(gx - 17, gx + 17, y - 0.9, y + 0.9, th - 0.3, th + 8.6))           # side stop
    for sx in (-1, 1):
        add(t, box(gx + sx * 15.5 - 1.5, gx + sx * 15.5 + 1.5, gy - P["mq_w"] / 2 - 0.5, gy + P["mq_w"] / 2 + 0.5, th - 0.3, th + 6.0))
        post, hole = boss(gx + sx * 4, gy + sx * (P["mq_w"] / 2 + 5.6), th - 0.3, th + 7.5, 3.9, deep=7)
        add(t, post)
        holes.append(hole)

    # light sensor: the board stands 11 mm off the lid, its LDR looks through a tapered hole
    lx, ly = X(h["ldr_c"][0]), h["ldr_c"][1]
    lw = P["ldr_w"]
    for sy in (-1, 1):
        y = ly + sy * (lw / 2 + 0.9)
        add(t, box(lx - 14, lx + 12, y - 0.9, y + 0.9, th - 0.3, th + 13.4))
        y = ly + sy * (lw / 2 - 0.6)
        add(t, box(lx - 14, lx + 12, y - 0.7, y + 0.7, th - 0.3, th + 11.0))
    holes.append(cyl(6.5, -0.5, th + 0.2, lx + 9.0, ly, r2=4.5))
    post, hole = boss(lx - 4, ly + lw / 2 + 5.4, th - 0.3, th + 12.5, 3.9, deep=8)
    add(t, post)
    holes.append(hole)

    # LaunchPad buttons, LED and reset; holes over the buzzer
    bx, by = h["lp_x"] + c, h["lp_y"] + c
    # the board is 25 mm down, so a loose pin in a guide tube reaches each button
    for x, y, bore in ((10.2, 5.0, 4.5), (40.6, 5.0, 4.5), (44.9, P["lp_l"] - 18.3, 2.5)):
        add(t, cyl(bore + 1.4, th - 0.3, th + 15.0, X(bx + x), by + y))
        holes.append(cyl(bore, -1, th + 16.0, X(bx + x), by + y))
    holes.append(cyl(3.5, -1, th + 1, X(bx + 48.4), by + P["lp_l"] - 25.0))
    gx, gy = X(h["a_x"] + P["pb_w"] / 2 + c), h["y"] + P["pb_l"] * 0.62
    for i in range(-4, 5):
        hl = 13 - abs(i) * 1.6
        holes.append(slot(gx + i * 4.6 - 1.1, gx + i * 4.6 + 1.1, gy - hl, gy + hl, -1, th + 1))
    gx = X(h["b_x"] + P["pb_w"] / 2 + c)
    for i in range(-3, 4):
        holes.append(slot(gx + i * 4.6 - 1.1, gx + i * 4.6 + 1.1, gy - 9, gy + 9, -1, th + 1))
    cut(t, *holes)
    return t


# ------------------------------------------------------------------ relay box
def pin_length(stick_out):
    """From the top of a LaunchPad button to the front of the lid, plus how far it sticks out."""
    return P["hub_depth"] + 2.6 - P["lp_under"] - P["lp_t"] - P["btn_h"] + stick_out


def button_pin():
    """Presses SW1 or SW2 through the lid. The wide end stays inside, so it can't fall out."""
    t = cyl(5.3, 0, 1.6, 0, 0)
    add(t, cyl(4.1, 1.0, pin_length(1.5), 0, 0))
    return t


def reset_pin():
    """Ends 1 mm below the front of the lid, so RESET takes a pen tip."""
    t = cyl(3.6, 0, 1.6, 0, 0)
    add(t, cyl(2.1, 1.0, pin_length(-1.0), 0, 0))
    return t


def relay_plan():
    r = {"bx": 8.5, "lv": 11.0, "mains": 19.0}
    r["iw"] = P["rm_l"] + 2 * r["bx"]
    r["il"] = r["lv"] + P["rm_w"] + r["mains"]
    e = 3.2
    r["lid"] = [(sx * (r["iw"] / 2 - e), y) for sx in (-1, 1) for y in (e, r["il"] - e)]
    return r


def relay_box():
    """y = 0 is the low-voltage wall, y = il the 220 V wall."""
    r, w, fl = relay_plan(), P["wall"], 2.6
    iw, il, top = r["iw"], r["il"], 2.6 + P["rm_h"]
    st = 5.0                                                # space under the module
    t = rbox(-iw / 2 - w, iw / 2 + w, -w, il + w, 0, top, 4.0)
    add(t, rbox(-iw / 2 - w - 11, iw / 2 + w + 11, il / 2 - 9, il / 2 + 9, 0, 3.2, 4.0))
    cut(t, rbox(-iw / 2, iw / 2, 0, il, fl, top + 1, 2.0))
    holes = []
    y0, y1 = r["lv"], r["lv"] + P["rm_w"]
    L = P["rm_l"]
    # rails under the two short sides; the module lies on them whatever its exact size
    for sx in (-1, 1):
        add(t, box(min(sx * L / 2, sx * (L / 2 - 6)), max(sx * L / 2, sx * (L / 2 - 6)), y0, y1, fl - 0.5, fl + st))
        add(t, box(min(sx * (L / 2 + 0.3), sx * (L / 2 + 2.1)), max(sx * (L / 2 + 0.3), sx * (L / 2 + 2.1)),
                   y1 - 14, y1 + 0.3, fl - 0.5, fl + st + 5.5))
        # 220 V end: the corner slides under a lip with a 45-degree underside
        x0, x1 = sx * (L / 2 + 2.1), sx * (L / 2 - 5.5)
        add(t, box(min(x0, x1), max(x0, x1), y1 + 0.3, y1 + 2.5, fl - 0.5, fl + st + 5.5))
        lip = box(min(x0, x1), max(x0, x1), y1 - 2.6, y1 + 0.4, fl + st + 2.0, fl + st + 5.5)
        cut(lip, tilted((x0 + x1) / 2, y1 - 2.6, fl + st + 2.0, 12, 4.1, 4.1, "X", 45))
        add(t, lip)
        # low-voltage end: clamp posts, in front of the module's corners
        post, hole = boss(sx * (L / 2 - 4.5), y0 - 4.4, fl - 0.5, fl + st + 1.5, 3.9, deep=6.5)
        add(t, post)
        holes.append(hole)
    for x, y in r["lid"]:
        post, hole = boss(x, y, fl - 0.5, top, 3.9, deep=14)
        add(t, post)
        holes.append(hole)
    for sx in (-1, 1):
        holes.append(cyl(P["m3_clear"] / 2, -1, 4, sx * (iw / 2 + w + 5.5), il / 2))
        for dx in (9.0, 20.0):                             # four 220 V wires, one hole each
            holes.append(cyl(P["mains_hole"] / 2, il - 1, il + w + 1, sx * dx, fl + st + 9.0, "Y"))
    holes.append(box(-9, 9, -w - 1, 1, fl, fl + 8))         # four jumper wires
    cut(t, *holes)
    return t


def relay_lid():
    """Printed face down."""
    r, w, c, th = relay_plan(), P["wall"], P["clr"], 2.6
    iw, il = r["iw"], r["il"]
    t = rbox(-iw / 2 - w, iw / 2 + w, -w, il + w, 0, th, 4.0)
    rim = rbox(-iw / 2 + c, iw / 2 - c, c, il - c, th - 0.3, th + 3, 1.8)
    cut(rim, rbox(-iw / 2 + c + 1.6, iw / 2 - c - 1.6, c + 1.6, il - c - 1.6, th - 1, th + 4, 1.2))
    cut(rim, *[cyl(5.0, th - 1, th + 4, x, y) for x, y in r["lid"]])
    add(t, rim)
    cut(t, *[cyl(P["m3_clear"] / 2, -1, th + 1, x, y) for x, y in r["lid"]])
    return t


# ------------------------------------------------------------------ sensors
def pir_case():
    """Motion sensor case, printed face down; the open back sits on the panel."""
    w, th, c = 2.2, 2.4, 0.3
    iw, ih = P["pir_w"] + 2 * c + 3.0, P["pir_h"] + 2 * c + 12.0
    d = th + P["pir_base"] + 1.6 + P["pir_depth"]
    t = rbox(-iw / 2 - w, iw / 2 + w, -ih / 2 - w, ih / 2 + w, 0, d, 4.0)
    for sx in (-1, 1):                                      # ears at the panel, with 45-degree undersides
        x0 = sx * (iw / 2 + w)
        ear = rbox(min(x0 - sx * 5, x0 + sx * 10), max(x0 - sx * 5, x0 + sx * 10), -7, 7, d - 14, d, 4.0)
        cut(ear, tilted(x0 + sx * 10, 0, d - 14, 15.6, 20, 15.6, "Y", 45))
        add(t, ear)
    cut(t, rbox(-iw / 2, iw / 2, -ih / 2, ih / 2, th, d + 1, 2.0))
    holes = [cyl(P["pir_lens"] / 2, -1, th + 1, 0, 0)]
    # stops around the board, then a clamp post above and below it
    z = th + P["pir_base"]
    for sx in (-1, 1):
        for sy in (-1, 1):
            x, y = sx * (P["pir_w"] / 2 + c), sy * (P["pir_h"] / 2 + c)
            add(t, box(min(x - sx * 6, x), max(x - sx * 6, x), min(y, y + sy * 1.6), max(y, y + sy * 1.6), th - 0.3, z + 3.0))
    for sy in (-1, 1):
        post, hole = boss(sy * 10.0, sy * (P["pir_h"] / 2 + c + 4.2), th - 0.3, z + 1.4, 3.9, deep=5.4)
        add(t, post)
        holes.append(hole)
    for sx in (-1, 1):
        holes.append(cyl(P["m3_clear"] / 2, d - 20, d + 1, sx * (iw / 2 + w + 5.2), 0))
        holes.append(cyl(3.4, d - 20, d - 3.2, sx * (iw / 2 + w + 5.2), 0))          # room for the screw head
    holes.append(box(-6, 6, -ih / 2 - w - 1, -ih / 2 + 1, d - 8, d + 1))                # cable, at the panel
    cut(t, *holes)
    return t


def lm35_cap():
    """Vented cap over the LM35; its wires go through an 8 mm hole in the panel."""
    ri, h = P["lm_in"] / 2, 26.0
    ro = ri + 2.2
    t = cyl(ro, 0, h, 0, 0)
    add(t, rbox(-17, 17, -6, 6, 0, 3.0, 5.0))
    cut(t, cyl(ri, -1, h - 1.8, 0, 0))
    for i in range(4):
        cut(t, tilted(0, 0, 14.0, 2 * ro + 4, 2.2, 14.0, "Z", 22.5 + i * 45))
    cut(t, *[cyl(P["m3_clear"] / 2, -1, 4, sx * 12.0, 0) for sx in (-1, 1)])
    return t


# ------------------------------------------------------------------ door
HX, HZ, HR = -30.0, 12.0, 3.4                                # hinge axis and barrel radius


def door_frame():
    """Lies flat on the panel. Hinge on the left, servo latch on the right, reed sensor on the top beam."""
    W, H = P["door_w"] / 2, P["door_h"]
    x0, x1, y0, y1 = -W - 15, W + 21, -11.0, H + 20
    t = rbox(x0, x1, y0, y1, 0, 8, 5.0)
    cut(t, box(-W, W, 0, H, 3, 9), box(-W + 3, W - 3, 3, H - 3, -1, 4))
    holes = []
    for a, b in ((4, 25.6), (66.4, 88)):                    # frame knuckles
        add(t, box(HX - HR, -W, a, b, 7, HZ), cyl(HR, a, b, HX, HZ, "Y"))
    holes.append(box(HX - HR - 1.2, -W + 0.1, 25.6, 66.4, 2.6, 9))                   # room for the leaf's barrel
    holes.append(cyl(P["pin_d"] / 2, 2, 90, HX, HZ, "Y"))
    # servo: stands upright, ears on two pillars, shaft level with the door knob
    sx = W + 3.0 + P["sv_w"] / 2
    ky = H / 2
    b0 = ky - P["sv_shaft"]
    b1 = b0 + P["sv_l"]
    zt = 3.6 + P["sv_tab_z"]
    xa, xb = sx - P["sv_w"] / 2, sx + P["sv_w"] / 2
    holes.append(box(xa, xb, b0, b1, 2.6, 60))
    for a, b in ((b0 - 7.2, b0), (b1, b1 + 7.2)):
        add(t, box(xa - 1.4, xb + 1.4, a, b, 7, zt))
        holes.append(box(sx - 3, sx + 3, a - 1, b + 1, 2.6, 11.5))                   # servo cable
    for s in (-1, 1):
        holes.append(cyl(0.85, zt - 9, zt + 1, sx, (b0 + b1) / 2 + s * P["sv_holes"] / 2))
    holes += [cyl(P["m3_clear"] / 2, -1, 9, x, y) for x in (x0 + 5.5, x1 - 5.5) for y in (y0 + 5.5, y1 - 5.5)]
    cut(t, *holes)
    return t


def door_leaf():
    """Printed on its back. z here is lowered by 3.3 mm from its place in the frame."""
    W, H, dz, g = P["door_w"] / 2, P["door_h"], 3.3, 0.6
    xl = -W + g
    t = box(xl, W - g, g, H - g, 0, 4.0)
    hz = HZ - dz
    # barrel on a web whose underside climbs at 45 degrees, so it prints without support
    k = HR * math.sin(math.radians(45))
    web = box(HX - k, -W + 8, 26.2, 65.8, 0, hz)
    cut(web, tilted(HX - k - 5, 46, hz - k - 5, 14.142, 60, 14.142, "Y", 45))
    cut(web, box(HX - 6, xl, 20, 70, -1, 1.2))
    add(t, web, cyl(HR, 26.2, 65.8, HX, hz, "Y"))
    cut(t, cyl(P["pin_d"] / 2 + 0.1, 20, 72, HX, hz, "Y"))
    # knob: the servo horn swings over it
    top = 3.6 + P["sv_tab_z"] + P["sv_horn_z"] - 1.2 - dz
    add(t, cyl(5.4, 3.9, top, W - 6.6, H / 2), cyl(5.4, 3.9, 5.5, W - 6.6, H / 2))
    # two shallow panels, so it reads as a door
    cut(t, rbox(-W + 12, W - 16, 8, 22, 3.2, 5, 2.0), rbox(-W + 12, W - 16, 50, 70, 3.2, 5, 2.0),
        rbox(-W + 12, W - 16, 28, 44, 3.2, 5, 2.0))
    return t


# ------------------------------------------------------------------ cables and clamps
def cable_channel(length=100.0):
    iw, ih, w, fl = P["ch_w"], P["ch_h"], 1.8, 3.0
    t = box(-iw / 2 - w, iw / 2 + w, -length / 2, length / 2, 0, fl + ih)
    for s in (-1, 1):
        x = s * (iw / 2 + w)
        add(t, rbox(min(x - s * 4, x + s * 10), max(x - s * 4, x + s * 10), s * 28 - 6, s * 28 + 6, 0, fl, 4.0))
    cut(t, box(-iw / 2, iw / 2, -length / 2 - 1, length / 2 + 1, fl, fl + ih + 1))
    cut(t, *[cyl(P["m3_clear"] / 2, -1, fl + 1, s * (iw / 2 + w + 5.0), s * 28) for s in (-1, 1)])
    # grooves under the floor: a cable tie round the lid needs a tool to remove (use them on 220 V runs)
    cut(t, *[box(-iw, iw, s * 12 - 1.9, s * 12 + 1.9, -1, 1.6) for s in (-1, 1)])
    return t


def cable_channel_lid(length=100.0):
    """Printed face down."""
    iw, w, c = P["ch_w"], 1.8, 0.15
    t = box(-iw / 2 - w, iw / 2 + w, -length / 2, length / 2, 0, 1.6)
    for s in (-1, 1):
        x = s * (iw / 2 - c)
        add(t, box(min(x, x - s * 1.4), max(x, x - s * 1.4), -length / 2 + 1, length / 2 - 1, 1.3, 5.6))
    return t


def cord_clamp():
    """Bridge that squeezes the mains lead against the panel, so a pull never reaches the joints.
    Printed standing on its long side."""
    d, b = P["cord_d"], 14.0
    half, hgt = d / 2 + 11.0, d + 3.2
    t = box(-half, half, 0, hgt, 0, b)                       # y is away from the panel here
    cut(t, box(-d / 2 - 0.4, d / 2 + 0.4, -1, d - 0.9 - d / 2, -1, b + 1), cyl(d / 2 + 0.4, -1, b + 1, 0, d - 0.9 - d / 2))
    for s in (-1, 1):
        cut(t, box(min(s * (d / 2 + 3), s * 40), max(s * (d / 2 + 3), s * 40), 4.0, 40, -1, b + 1))
        cut(t, cyl(P["m3_clear"] / 2, -1, 5, s * (d / 2 + 6.8), b / 2, "Y"))
    for z in (4.0, 10.0):                                   # teeth
        add(t, box(-d / 2 + 1, d / 2 - 1, d - 0.9 - 0.6, d, z - 0.8, z + 0.8))
    return t


def clamp_tab():
    """Holds a board down by its edge. The slot lets it slide to suit the board."""
    t = rbox(-9, 9, -4.5, 4.5, 0, 2.2, 2.0)
    cut(t, slot(-5.2, 4.0, -P["m3_clear"] / 2, P["m3_clear"] / 2, -1, 3))
    return t


# name: (builder, how many to print, text to engrave [(text, size, x, y, mirrored)])
def parts():
    h, r = hub_plan(), relay_plan()
    bx = h["lp_x"] + P["clr"]
    by = h["lp_y"] + P["clr"]
    X = lambda x: h["iw"] - x
    return [
        ("hub_base", hub_base, 1, []),
        ("hub_lid", hub_lid, 1, [("HEARTH", 9.0, X(h["a_x"] + 60), h["ih"] - 12.0), ("LAMP", 3.6, X(bx + 10.2), by + 13.5),
                                 ("PLUG", 3.6, X(bx + 40.6), by + 13.5), ("RESET", 3.2, X(bx + 34.0), by + P["lp_l"] - 18.3)]),
        ("button_pin", button_pin, 2, []),
        ("reset_pin", reset_pin, 1, []),
        ("relay_box", relay_box, 1, []),
        ("relay_lid", relay_lid, 1, [("220 V", 13.0, 0, r["il"] * 0.60), ("UNPLUG FIRST", 5.6, 0, r["il"] * 0.34)]),
        ("pir_case", pir_case, 1, []),
        ("lm35_cap", lm35_cap, 1, []),
        ("door_frame", door_frame, 1, []),
        ("door_leaf", door_leaf, 1, []),
        ("cable_channel", cable_channel, 6, []),
        ("cable_channel_lid", cable_channel_lid, 6, []),
        ("cord_clamp", cord_clamp, 2, []),
        ("clamp_tab", clamp_tab, 16, []),
    ]


# ------------------------------------------------------------------ Fusion document
def read_params(design):
    ups = design.userParameters
    for name, (v, note) in PARAMS.items():
        p = ups.itemByName(name)
        if not p:
            p = ups.add(name, adsk.core.ValueInput.createByString(f"{v} mm"), "mm", note)
        P[name] = p.value * 10.0


def engrave(comp, body, items):
    """Text cut 0.6 mm into the front. The front prints on the bed, so the text is drawn mirrored."""
    if not items:
        return
    sk = comp.sketches.add(comp.xYConstructionPlane)
    for s, size, x, y in items:
        n = len(s)
        wd = n * size * 0.95 + 6
        ti = sk.sketchTexts.createInput2(s, mm(size))
        ti.isHorizontalFlip = True
        ti.fontName = "Arial"
        ti.textStyle = adsk.fusion.TextStyles.TextStyleBold
        ti.setAsMultiLine(pt(x - wd / 2, y - size, 0), pt(x + wd / 2, y + size, 0),
                          adsk.core.HorizontalAlignments.CenterHorizontalAlignment,
                          adsk.core.VerticalAlignments.MiddleVerticalAlignment, 0)
        st = sk.sketchTexts.add(ti)
        ei = comp.features.extrudeFeatures.createInput(st, adsk.fusion.FeatureOperations.CutFeatureOperation)
        ei.setDistanceExtent(False, adsk.core.ValueInput.createByReal(mm(0.6)))
        ei.participantBodies = [body]
        comp.features.extrudeFeatures.add(ei)
    sk.isVisible = False


def soften(comp, body, size=0.8):
    """Small chamfer round the outline that sits on the print bed or faces the room."""
    for f in body.faces:
        g = f.geometry
        if g.surfaceType == adsk.core.SurfaceTypes.PlaneSurfaceType and abs(f.centroid.z) < 1e-5 and abs(g.normal.z) > 0.99:
            for loop in f.loops:
                if loop.isOuter:
                    es = adsk.core.ObjectCollection.create()
                    for e in loop.edges:
                        es.add(e)
                    ci = comp.features.chamferFeatures.createInput2()
                    ci.chamferEdgeSets.addEqualDistanceChamferEdgeSet(es, adsk.core.ValueInput.createByReal(mm(size)), False)
                    comp.features.chamferFeatures.add(ci)
                    return True
    return False


def build(design, log=print):
    global tbm
    tbm = adsk.fusion.TemporaryBRepManager.get()
    design.designType = adsk.fusion.DesignTypes.ParametricDesignType
    read_params(design)
    root = design.rootComponent
    names = {p[0] for p in parts()}
    for occ in list(root.occurrences):
        if occ.component.name.split(" ")[0] in names:
            occ.deleteMe()
    x, y, row = 0.0, 0.0, 0.0
    made = []
    for name, fn, qty, text in parts():
        solid = fn()
        bb = solid.boundingBox
        sx, sy = (bb.maxPoint.x - bb.minPoint.x) * 10, (bb.maxPoint.y - bb.minPoint.y) * 10
        if x + sx > 430:
            x, y, row = 0.0, y - row - 20, 0.0
        m = adsk.core.Matrix3D.create()
        m.translation = adsk.core.Vector3D.create(mm(x) - bb.minPoint.x, mm(y - sy) - bb.minPoint.y, 0)
        x, row = x + sx + 20, max(row, sy)
        occ = root.occurrences.addNewComponent(m)
        comp = occ.component
        comp.name = name
        comp.description = f"print {qty}"
        bf = comp.features.baseFeatures.add()
        bf.startEdit()
        body = comp.bRepBodies.add(solid, bf)
        body.name = name
        bf.finishEdit()
        body = comp.bRepBodies.item(0)
        if name in ("hub_lid", "relay_lid", "pir_case"):
            soften(comp, body)
            body = comp.bRepBodies.item(0)
        engrave(comp, body, text)
        body = comp.bRepBodies.item(0)
        bb = body.boundingBox
        made.append((name, qty, comp))
        log("PART %-18s x%-2d bodies=%d lumps=%d size=%.1f x %.1f x %.1f zmin=%.2f vol=%.1f cm3" % (
            name, qty, comp.bRepBodies.count, body.lumps.count, (bb.maxPoint.x - bb.minPoint.x) * 10,
            (bb.maxPoint.y - bb.minPoint.y) * 10, (bb.maxPoint.z - bb.minPoint.z) * 10, bb.minPoint.z * 10, body.volume))
    return made


def export(design, made, out, log=print):
    em = design.exportManager
    os.makedirs(os.path.join(out, "stl"), exist_ok=True)
    for name, qty, comp in made:
        o = em.createSTLExportOptions(comp.bRepBodies.item(0), os.path.join(out, "stl", name + ".stl"))
        o.sendToPrintUtility = False
        o.isBinaryFormat = True
        o.meshRefinement = adsk.fusion.MeshRefinementSettings.MeshRefinementHigh
        o.unitType = adsk.fusion.DistanceUnits.MillimeterDistanceUnits
        if not em.execute(o):
            raise RuntimeError("STL export failed: " + name)
    em.execute(em.createSTEPExportOptions(os.path.join(out, "hearth_parts.step")))
    em.execute(em.createFusionArchiveExportOptions(os.path.join(out, "hearth_parts.f3d")))
    log("exported to", out)


def run(context):
    app = adsk.core.Application.get()
    design = adsk.fusion.Design.cast(app.activeProduct)
    made = build(design)
    if OUT:
        export(design, made, OUT)
    app.activeViewport.fit()
