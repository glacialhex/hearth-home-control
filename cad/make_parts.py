"""
make_parts.py - parametric 3D-printable parts for the CSE322 home-control panel.

Run headless (from the repo root):
    /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup -P cad/make_parts.py

Writes cad/stl/*.stl (units: mm), cad/home_control_parts.blend and cad/preview.png.
Every size is in the PARAMETERS block. Values marked MEASURE come from typical
modules; check them with calipers against your parts before printing.
1 Blender unit = 1 mm here, and the STL files are written in mm.
"""
import math
import os
import struct

import bmesh
import bpy
from mathutils import Matrix, Vector

# ============================================================== PARAMETERS
OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)))
CLR = 0.4            # printing clearance per side

# EK-TM4C123GXL LaunchPad: 2000 x 2600 mil (TI SPMU296, Figure 4-2). No mounting holes.
LP_W, LP_L, LP_T = 50.8, 66.04, 1.6
LP_UNDER = 12.0      # space under the board for the bottom header pins (they stick out ~8-9 mm)
LP_RIBS = True       # two support ribs under the middle of the board (between the header rows)

# 2-channel 5 V relay module (SRD-05VDC-SL-C type). MEASURE: these vary between sellers.
RM_W, RM_L = 50.5, 39.0          # board size: X along the two relays, Y across
RM_HOLE_DX, RM_HOLE_DY = 45.0, 33.5
RM_HEIGHT = 19.0                 # PCB bottom to top of relays
RM_STANDOFF = 5.0

# HC-05 on its ZS-040 carrier board. MEASURE.
HC_W, HC_L, HC_T = 16.0, 37.5, 6.0

# Magnetic door switch (MC-38 type): sensor and magnet bodies are about 27 x 14 x 8 mm.
DOOR_W, DOOR_H = 56.0, 92.0
HINGE_PIN_D = 2.1    # 1.75 mm filament or a 2 mm nail as the hinge pin

M3_CLEAR = 3.4       # through hole for an M3 / 3.5 mm wood screw
M3_PILOT = 2.6       # self-tapping M3 into plastic
SEG = 64


# ============================================================== mesh helpers
def _obj(name, bm):
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    return ob


def box(x0, x1, y0, y1, z0, z1, name="box"):
    """Axis-aligned box from min/max corners."""
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=(x1 - x0, y1 - y0, z1 - z0), verts=bm.verts)
    bmesh.ops.translate(bm, vec=((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2), verts=bm.verts)
    return _obj(name, bm)


def cyl(r, z0, z1, x=0.0, y=0.0, axis="Z", seg=SEG, name="cyl"):
    """Cylinder of radius r spanning z0..z1 along 'axis', centred on (x, y) in the other two axes."""
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=r, radius2=r, depth=z1 - z0)
    bmesh.ops.translate(bm, vec=(0, 0, (z0 + z1) / 2), verts=bm.verts)
    if axis == "X":
        bmesh.ops.rotate(bm, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(90), 3, "Y"), verts=bm.verts)
        bmesh.ops.translate(bm, vec=(0, x, y), verts=bm.verts)   # x,y mean (Y, Z) here
    elif axis == "Y":
        bmesh.ops.rotate(bm, cent=(0, 0, 0), matrix=Matrix.Rotation(math.radians(-90), 3, "X"), verts=bm.verts)
        bmesh.ops.translate(bm, vec=(x, 0, y), verts=bm.verts)   # x,y mean (X, Z) here
    else:
        bmesh.ops.translate(bm, vec=(x, y, 0), verts=bm.verts)
    return _obj(name, bm)


def text(body, size, extrude, x, y, z, name="text"):
    cu = bpy.data.curves.new(name, "FONT")
    cu.body = body
    cu.size = size
    cu.extrude = extrude / 2
    cu.align_x = "CENTER"
    cu.align_y = "CENTER"
    tmp = bpy.data.objects.new(name + "_tmp", cu)
    bpy.context.scene.collection.objects.link(tmp)
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(tmp.evaluated_get(dg))
    bpy.data.objects.remove(tmp, do_unlink=True)
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    me.transform(Matrix.Translation((x, y, z + extrude / 2)))
    return ob


def _apply_bool(target, other, op):
    mod = target.modifiers.new("b", "BOOLEAN")
    mod.operation = op
    mod.object = other
    mod.solver = "EXACT"
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(target.evaluated_get(dg))
    target.modifiers.clear()
    old = target.data
    target.data = me
    bpy.data.meshes.remove(old)
    bpy.data.objects.remove(other, do_unlink=True)


def union(target, *others):
    for o in others:
        _apply_bool(target, o, "UNION")
    return target


def cut(target, *cutters):
    for c in cutters:
        _apply_bool(target, c, "DIFFERENCE")
    return target


def m3_hole(x, y, z0=-1, z1=20, d=M3_CLEAR):
    return cyl(d / 2, z0, z1, x, y)


def countersink(x, y, top_z, d=M3_CLEAR, head=6.4):
    """Through hole plus a 90-degree countersink opening at top_z."""
    bm = bmesh.new()
    depth = (head - d) / 2
    bmesh.ops.create_cone(bm, cap_ends=True, segments=SEG, radius1=d / 2, radius2=head / 2 + 0.2, depth=depth + 0.2)
    bmesh.ops.translate(bm, vec=(x, y, top_z - depth / 2 + 0.1), verts=bm.verts)
    return _obj("csk", bm)


# ============================================================== parts
def launchpad_tray():
    """Corner cradle that holds the LaunchPad by its edges, raised for the bottom header pins.
    The USB edge (+Y) is left open for the cables. The window lets wires drop behind the panel."""
    iw, il = LP_W + 2 * CLR, LP_L + 2 * CLR
    wall, base, post, ledge = 2.4, 3.0, 12.0, 7.0
    top = base + LP_UNDER + LP_T + 2.2
    ow, ol = iw + 2 * wall, il + 2 * wall
    tray = box(-ow / 2 - 9, ow / 2 + 9, -ol / 2, ol / 2 + 12, 0, base, "launchpad_tray")
    parts = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            cx, cy = sx * iw / 2, sy * il / 2
            # side wall along the long edge
            parts.append(box(min(cx, cx + sx * wall), max(cx, cx + sx * wall),
                             min(cy, cy - sy * post), max(cy, cy - sy * post), base - 0.01, top))
            # ledge under the board corner
            parts.append(box(min(cx, cx - sx * ledge), max(cx, cx - sx * ledge),
                             min(cy, cy - sy * ledge), max(cy, cy - sy * ledge), base - 0.01, base + LP_UNDER))
            if sy < 0:   # end wall + corner, only at the end away from the USB connectors
                parts.append(box(min(cx + sx * wall, cx - sx * post), max(cx + sx * wall, cx - sx * post),
                                 cy - wall, cy, base - 0.01, top))
    if LP_RIBS:
        for sx in (-1, 1):
            parts.append(box(sx * 14 - 1.2, sx * 14 + 1.2, -16, 16, base - 0.01, base + LP_UNDER))
    union(tray, *parts)
    holes = [m3_hole(sx * (ow / 2 + 4.5), sy * (ol / 2 - 8)) for sx in (-1, 1) for sy in (-1, 1)]
    window = box(-11, 11, -20, 20, -1, base + 1)
    zip_slots = [box(sx * 9 - 1.75, sx * 9 + 1.75, ol / 2 + 4, ol / 2 + 8, -1, base + 1) for sx in (-1, 1)]  # USB cable tie
    cut(tray, *holes, window, *zip_slots)
    return tray


def relay_box():
    """Closed box for the relay module: mains cables leave through the +Y wall,
    the low-voltage header wires through the slot in the -Y wall."""
    wall, floor_t = 2.4, 2.4
    cable_room = 9.0
    margin = 7.0                                        # keeps the lid-screw bosses clear of the module
    iw = RM_W + 2 * margin
    il = RM_L + 2 * margin + cable_room
    ih = RM_STANDOFF + RM_HEIGHT + 4.0
    ow, ol, oh = iw + 2 * wall, il + 2 * wall, floor_t + ih
    body = box(-ow / 2, ow / 2, -ol / 2, ol / 2, 0, oh, "relay_box")
    cut(body, box(-iw / 2, iw / 2, -il / 2, il / 2, floor_t, oh + 1))
    my = -il / 2 + margin + RM_L / 2                    # module centre, pushed to the -Y side
    adds = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            adds.append(cyl(3.0, floor_t - 0.01, floor_t + RM_STANDOFF, sx * RM_HOLE_DX / 2, my + sy * RM_HOLE_DY / 2))
            adds.append(cyl(3.6, floor_t - 0.01, oh, sx * (iw / 2 - 2.6), sy * (il / 2 - 2.6)))
    for sx in (-1, 1):                                  # mounting tabs
        adds.append(box(sx * ow / 2 - (0 if sx > 0 else 11), sx * ow / 2 + (11 if sx > 0 else 0), -9, 9, 0, 3.0))
    union(body, *adds)
    holes = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            holes.append(cyl(M3_PILOT / 2, floor_t, floor_t + RM_STANDOFF + 1, sx * RM_HOLE_DX / 2, my + sy * RM_HOLE_DY / 2))
            holes.append(cyl(M3_PILOT / 2, oh - 12, oh + 1, sx * (iw / 2 - 2.6), sy * (il / 2 - 2.6)))
        holes.append(m3_hole(sx * (ow / 2 + 5.5), 0, -1, 5))
    cable_z = floor_t + RM_STANDOFF + 1.6 + 7.0
    for sx in (-1, 1):                                  # mains cable entries
        holes.append(cyl(4.0, ol / 2 - wall - 1, ol / 2 + 1, sx * 12.5, cable_z, axis="Y"))
    holes.append(box(-12, 12, -ol / 2 - 1, -ol / 2 + wall + 1, floor_t + RM_STANDOFF, floor_t + RM_STANDOFF + 12))
    cut(body, *holes)

    lid = box(-ow / 2, ow / 2, -ol / 2, ol / 2, 0, 2.4, "relay_box_lid")
    lip = box(-iw / 2 + CLR, iw / 2 - CLR, -il / 2 + CLR, il / 2 - CLR, -2.5, 0.01)
    cut(lip, box(-iw / 2 + CLR + 1.6, iw / 2 - CLR - 1.6, -il / 2 + CLR + 1.6, il / 2 - CLR - 1.6, -3, 1))
    for sx in (-1, 1):
        for sy in (-1, 1):                              # clear the corner bosses
            cut(lip, cyl(4.4, -3, 1, sx * (iw / 2 - 2.6), sy * (il / 2 - 2.6)))
    union(lid, lip)
    cut(lid, text("220 V", 9.0, 1.2, 0, 6, 1.8, "t1"), text("UNPLUG FIRST", 4.2, 1.2, 0, -7, 1.8, "t2"))
    cut(lid, *[countersink(sx * (iw / 2 - 2.6), sy * (il / 2 - 2.6), 2.4) for sx in (-1, 1) for sy in (-1, 1)],
        *[m3_hole(sx * (iw / 2 - 2.6), sy * (il / 2 - 2.6), -4, 4) for sx in (-1, 1) for sy in (-1, 1)])
    return body, lid


def hc05_cradle():
    """Open cradle; the header end (-Y) is open so the wires plug straight in."""
    iw, il, wall, base = HC_W + 2 * CLR, HC_L + 2 * CLR, 1.8, 2.0
    ow = iw + 2 * wall
    c = box(-ow / 2, ow / 2, -il / 2, il / 2 + wall + 10, 0, base, "hc05_cradle")
    union(c, box(-ow / 2, ow / 2, -il / 2, il / 2 + wall, base - 0.01, base + HC_T))
    cut(c, box(-iw / 2, iw / 2, -il / 2 - 1, il / 2, base, base + HC_T + 1))
    # small lips that the board clicks under
    for sx in (-1, 1):
        x0, x1 = (iw / 2 - 0.8, iw / 2 + 0.5) if sx > 0 else (-iw / 2 - 0.5, -iw / 2 + 0.8)
        union(c, box(x0, x1, -6, 6, base + HC_T - 1.0, base + HC_T))   # board slides in from the open end
    cut(c, m3_hole(0, il / 2 + wall + 5), box(-4, 4, -6, 6, -1, base + 1))   # screw + LED/wire window
    return c


def lm35_cap():
    """Vented cap; the wires go through the panel under it."""
    r_out, r_in, h = 8.0, 5.5, 24.0
    cap = cyl(r_out, 0, h, name="lm35_cap")
    union(cap, box(-15, 15, -6, 6, 0, 2.4))
    cut(cap, cyl(r_in, -1, h - 1.6), cyl(3.5, -1, 3))
    slots = []
    for i in range(6):
        a = i * math.pi / 3
        s = box(-1.0, 1.0, r_in - 1, r_out + 1, 6, h - 4)
        s.data.transform(Matrix.Rotation(a, 4, "Z"))
        slots.append(s)
    cut(cap, *slots, m3_hole(-11, 0), m3_hole(11, 0))
    return cap


def door_frame_and_leaf():
    """Miniature door for the magnetic switch demo. Sensor goes on the wide right post,
    magnet on the door front next to it. Hinge pin: 1.75 mm filament or a 2 mm nail."""
    half = DOOR_W / 2
    post_l, post_r = 8.0, 16.0
    zt = DOOR_H + 5.0                                   # underside of the top beam
    ax, ay = -half - 1.0, -8.5                          # hinge axis
    frame = box(-half - 1 - post_l - 7, half + 1 + post_r + 7, -16, 12, 0, 3.0, "door_frame")
    union(frame,
          box(-half - 1 - post_l, -half - 1, -4, 4, 2.99, zt + 8),          # hinge post
          box(half + 1, half + 1 + post_r, -4, 4, 2.99, zt + 8),            # latch post (sensor pad)
          box(-half - 1 - post_l, half + 1 + post_r, -4, 4, zt, zt + 8),    # top beam
          box(half - 2, half + 1.01, 2, 4, 2.99, zt + 0.01))                # door stop strip
    knuckles = []
    for z0, z1 in ((8, 30), (70, 92)):
        knuckles.append(cyl(4.0, z0, z1, ax, ay))
        knuckles.append(box(-half - 1 - post_l, ax, ay - 1, -3.5, z0, z1))
    union(frame, *knuckles)
    cut(frame, cyl(HINGE_PIN_D / 2, 5, 95, ax, ay),
        cyl(3.0, -1, 4, half + 1 + post_r / 2, 8),                          # sensor wire hole
        *[m3_hole(x, y) for x in (-half - post_l - 4, half + post_r + 4) for y in (-12, 8)])

    leaf = box(-half, half, -2, 2, 4.5, zt - 1.5, "door_leaf")
    union(leaf,
          cyl(4.0, 30.6, 69.4, ax, ay),
          box(ax + 0.6, -half + 6, ay - 1, -1.9, 30.6, 69.4),
          cyl(3.0, -8, -1.9, half - 10, 50, axis="Y"))                      # knob
    cut(leaf, cyl(HINGE_PIN_D / 2 + 0.15, 25, 75, ax, ay))
    return frame, leaf


def cable_saddle():
    """Screw-down clip for a wire bundle up to 10 mm."""
    s = cyl(7.0, -5, 5, 0, 0, axis="X", name="cable_saddle")
    cut(s, cyl(5.2, -6, 6, 0, 0, axis="X"), box(-6, 6, -8, 8, -8, 0))
    union(s, box(-5, 5, -15, -5.0, 0, 2.0), box(-5, 5, 5.0, 15, 0, 2.0))
    cut(s, m3_hole(0, -10.5), m3_hole(0, 10.5))
    return s


def cable_channel(length=100.0):
    """U-channel with a press-on lid to hide the low-voltage wires along the panel."""
    iw, ih, w = 12.0, 10.0, 1.6
    ch = box(-iw / 2 - w, iw / 2 + w, -length / 2, length / 2, 0, w + ih, "cable_channel")
    cut(ch, box(-iw / 2, iw / 2, -length / 2 - 1, length / 2 + 1, w, w + ih + 1),
        *[countersink(0, y, w) for y in (-length / 4, length / 4)],
        *[m3_hole(0, y, -1, w + 1) for y in (-length / 4, length / 4)])
    lid = box(-iw / 2 - w, iw / 2 + w, -length / 2, length / 2, 0, 1.4, "cable_channel_lid")
    legs = [box(sx * (iw / 2 - CLR) - (1.2 if sx > 0 else 0), sx * (iw / 2 - CLR) + (0 if sx > 0 else 1.2),
                -length / 2 + 2, length / 2 - 2, -3.5, 0.01) for sx in (-1, 1)]
    union(lid, *legs)
    return ch, lid


# ============================================================== output
def write_stl(ob, path):
    dg = bpy.context.evaluated_depsgraph_get()
    ev = ob.evaluated_get(dg)
    me = ev.to_mesh()
    me.calc_loop_triangles()
    with open(path, "wb") as f:
        f.write(b"CSE322 home control part".ljust(80, b" "))
        f.write(struct.pack("<I", len(me.loop_triangles)))
        for t in me.loop_triangles:
            v = [me.vertices[i].co for i in t.vertices]
            n = (v[1] - v[0]).cross(v[2] - v[0])
            n = n.normalized() if n.length > 0 else Vector((0, 0, 0))
            f.write(struct.pack("<12fH", *n, *v[0], *v[1], *v[2], 0))
    ev.to_mesh_clear()


def check(ob):
    bm = bmesh.new()
    bm.from_mesh(ob.data)
    bad = sum(1 for e in bm.edges if not e.is_manifold)
    dims = tuple(round(d, 1) for d in ob.dimensions)
    vol = bm.calc_volume(signed=False)
    bm.free()
    return {"name": ob.name, "size_mm": dims, "volume_cm3": round(vol / 1000, 1), "non_manifold_edges": bad}


def render_preview(objs, path):
    scn = bpy.context.scene
    palette = [(0.85, 0.2, 0.2), (0.2, 0.55, 0.3), (0.2, 0.45, 0.85), (0.95, 0.65, 0.1),
               (0.6, 0.3, 0.75), (0.15, 0.65, 0.7), (0.55, 0.55, 0.55)]
    for i, o in enumerate(objs):
        o.color = (*palette[i % len(palette)], 1.0)
    scn.render.engine = "BLENDER_WORKBENCH"
    scn.display.shading.light = "STUDIO"
    scn.display.shading.color_type = "OBJECT"
    scn.display.shading.show_cavity = True
    scn.render.resolution_x, scn.render.resolution_y = 1600, 1000
    scn.render.film_transparent = False
    scn.world = scn.world or bpy.data.worlds.new("w")
    cam_data = bpy.data.cameras.new("cam")
    cam_data.type = "ORTHO"
    cam = bpy.data.objects.new("cam", cam_data)
    scn.collection.objects.link(cam)
    lo = Vector((min(o.location.x - o.dimensions.x / 2 for o in objs), min(o.location.y - o.dimensions.y / 2 for o in objs), 0))
    hi = Vector((max(o.location.x + o.dimensions.x / 2 for o in objs), max(o.location.y + o.dimensions.y / 2 for o in objs), 0))
    c = (lo + hi) / 2
    cam_data.ortho_scale = max(hi.x - lo.x, (hi.y - lo.y) * 1.6) * 0.95
    d = 600
    cam.location = c + Vector((d * 0.55, -d * 0.75, d * 0.65))
    cam.rotation_euler = (c - cam.location).to_track_quat("-Z", "Y").to_euler()
    scn.camera = cam
    scn.render.filepath = path
    bpy.ops.render.render(write_still=True)


def main():
    for o in list(bpy.data.objects):
        bpy.data.objects.remove(o, do_unlink=True)
    stl_dir = os.path.join(OUT_DIR, "stl")
    os.makedirs(stl_dir, exist_ok=True)

    built = [launchpad_tray(), *relay_box(), hc05_cradle(), lm35_cap(),
             *door_frame_and_leaf(), cable_saddle(), *cable_channel()]
    report = []
    for ob in built:
        write_stl(ob, os.path.join(stl_dir, ob.name + ".stl"))
        report.append(check(ob))

    # lay the parts out on a grid for the .blend and the preview
    x = y = row_h = 0.0
    for ob in built:
        w, d = ob.dimensions.x, ob.dimensions.y
        if x + w > 330:
            x, y, row_h = 0.0, y - row_h - 25, 0.0
        ob.location = (x + w / 2, y - d / 2, 0)
        x += w + 25
        row_h = max(row_h, d)
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT_DIR, "home_control_parts.blend"))
    try:
        render_preview(built, os.path.join(OUT_DIR, "preview.png"))
    except Exception as e:  # rendering is a nice-to-have
        print("preview render failed:", e)

    for r in report:
        print("PART", r)


main()
