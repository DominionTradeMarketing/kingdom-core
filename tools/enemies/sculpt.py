"""Toolkit for the reference-based enemy remodels (thread "Redesign enemy looks from references").

What changed from the first art pass (paint.py / creatures.py), following the Blockbench Minecraft style guide and
the mob mods we used as references (Mowzie's Mobs, Alex's Mobs, Born in Chaos, Fresh Animations):
- Shapes first: exaggerated proportions (heavy brutes are hunched with huge shoulders/forearms and short legs),
  limbs split at elbows/knees so poses and animations bend, parts tilted with cube rotations instead of stair steps.
- Secondary silhouette from cheap planes: moss drapes, grass tufts, feathers and fur tufts are two-sided cutout
  planes with ragged alpha edges, not extra boxes.
- Textures: hand-picked 5-step hue-shifted ramps per material, clustered value patches (never per-pixel noise),
  light from above (top > sides > bottom), ambient occlusion at the bottom of side faces and under overhangs,
  and drips where one material laps over another.
- Animations: overlapping motion (forearms and hands lag the upper arm, head counters the body), weight
  (root bob at double step frequency, body roll), and anticipation on attacks.
"""
import math

import make_enemies as me
from make_skins import hexc


def _h(*vals):
    n = 2166136261
    for v in vals:
        n = ((n ^ (int(v) & 0xFFFFFFFF)) * 16777619) & 0xFFFFFFFF
    return n / 0xFFFFFFFF


def vnoise(x, y, scale, seed):
    """Smooth value noise (0..1) on a coarse grid: gives clusters of 2-4 pixels, not salt-and-pepper."""
    gx, gy = x / scale, y / scale
    x0, y0 = math.floor(gx), math.floor(gy)
    fx, fy = gx - x0, gy - y0
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = _h(x0, y0, seed), _h(x0 + 1, y0, seed)
    c, d = _h(x0, y0 + 1, seed), _h(x0 + 1, y0 + 1, seed)
    return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy


def rgba(c, a=255):
    if isinstance(c, str):
        c = hexc(c)
    return tuple(c[:3]) + (a,)


class Ramp:
    """Five (or more) hand-picked colours, darkest first. Index 2 is the midtone."""

    def __init__(self, *cols):
        self.c = [rgba(c) for c in cols]

    def __getitem__(self, i):
        return self.c[max(0, min(len(self.c) - 1, i))]


LIGHT = {"top": 1, "north": 0, "south": -1, "east": 0, "west": 0, "bottom": -2}


def _light(face, y, h, ao=True):
    k = LIGHT[face]
    if face in ("north", "south", "east", "west") and h >= 3:
        t = y / (h - 1)
        if ao and t > 0.8:
            k -= 1
        elif h >= 7 and t < 0.12:
            k += 1
    return k


class Mat:
    """A material: ramp + clustered patches. Call as a paint fn: mat(geo, faces)."""

    def __init__(self, ramp, mid=2, scale=2.6, lo=0.32, hi=0.70, seed=1, ao=True, alpha=255, streak=False):
        self.r, self.mid, self.scale, self.lo, self.hi, self.seed = ramp, mid, scale, lo, hi, seed
        self.ao, self.alpha, self.streak = ao, alpha, streak

    def level(self, face, x, y, w, h, gx=0, gy=0):
        n = vnoise(gx + x, (gy + y) * (0.45 if self.streak else 1), self.scale, self.seed)
        k = self.mid + _light(face, y, h, self.ao)
        if n < self.lo:
            k -= 1
        elif n > self.hi:
            k += 1
        return k

    def px(self, face, x, y, w, h, gx=0, gy=0):
        c = self.r[self.level(face, x, y, w, h, gx, gy)]
        return c[:3] + (self.alpha,)

    def __call__(self, geo, faces):
        for face, (fx, fy, w, h) in faces.items():
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), self.px(face, x, y, w, h, fx, fy))


def put(geo, faces, face, x, y, col):
    fx, fy, w, h = faces[face]
    if x < 0:
        x += w
    if y < 0:
        y += h
    if 0 <= x < w and 0 <= y < h:
        geo.img.putpixel((fx + x, fy + y), rgba(col) if not (isinstance(col, tuple) and len(col) == 4) else col)


def rect(geo, faces, face, x, y, w, h, col):
    for yy in range(h):
        for xx in range(w):
            put(geo, faces, face, x + xx, y + yy, col)


def overlay(base, *steps):
    """Paint fn: base material, then each step fn(geo, faces) on top."""
    def fn(geo, faces):
        base(geo, faces)
        for s in steps:
            s(geo, faces)
    return fn


def drip(top_mat, band=3, var=3, sides=("north", "south", "east", "west"), shadow=None, top=True, seed=5):
    """Second material lapping over the top edge of the side faces with a ragged lower edge (moss, snow, fur mantle).
    shadow: colour for the one-pixel shade cast on the base material just under the edge."""
    def fn(geo, faces):
        if top and "top" in faces:
            top_mat(geo, {"top": faces["top"]})
        for f in sides:
            fx, fy, w, h = faces[f]
            for x in range(w):
                d = band + int(_h(fx + x, seed) * (var + 1)) - (1 if _h(fx + x, seed, 3) > 0.8 else 0)
                d = min(h, max(1, d))
                for y in range(d):
                    geo.img.putpixel((fx + x, fy + y), top_mat.px(f, x, y, w, max(h, d + 2), fx, fy))
                if y + 1 < h and shadow:
                    geo.img.putpixel((fx + x, fy + d), rgba(shadow))
    return fn


def ragged_plane(mat, edge="bottom", var=3, holes=0.0, seed=9, keep=1):
    """Paint fn for a zero-thickness plane: material with a ragged transparent edge (drapes, fringes)."""
    def fn(geo, faces):
        for f, (fx, fy, w, h) in faces.items():
            if w == 0 or h == 0:
                continue
            for x in range(w):
                cut = int(_h(x, seed) * (var + 1))
                if x % 3 == 1:
                    cut = max(0, cut - 1)
                for y in range(h):
                    yy = (h - 1 - y) if edge == "bottom" else y
                    a = 0 if yy < cut and y >= keep else 255
                    if a and holes and _h(x, y, seed, 2) < holes and 1 < y < h - 2:
                        a = 0
                    col = mat.px("north", x, y, w, h, fx, fy) if a else (0, 0, 0, 0)
                    geo.img.putpixel((fx + x, fy + y), col[:3] + (a,))
    return fn


def blades(ramp, seed=3, density=0.55):
    """Paint fn for a grass/fern tuft plane: vertical blades of varying height, lighter at the tips."""
    def fn(geo, faces):
        for f, (fx, fy, w, h) in faces.items():
            if w == 0 or h == 0:
                continue
            for x in range(w):
                for y in range(h):
                    geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
                if _h(x, seed) > density and x not in (w // 2,):
                    continue
                top = int(_h(x, seed, 1) * (h * 0.6))
                for y in range(top, h):
                    t = (y - top) / max(1, h - top)
                    geo.img.putpixel((fx + x, fy + y), ramp[3 if t < 0.25 else (2 if t < 0.7 else 1)])
    return fn


def feathers_plane(ramp, tip_ramp=None, length_var=4, seed=4, edge="bottom", bar_every=0, slope=0.0):
    """Paint fn for a flight-feather plane: one feather per 2 columns with a pointed tip, a light shaft and dark
    bars. slope > 0 makes feathers longer towards one side (a fanned wing edge); length_var staggers neighbours."""
    tip_ramp = tip_ramp or ramp

    def fn(geo, faces):
        for f, (fx, fy, w, h) in faces.items():
            if w == 0 or h == 0:
                continue
            nf = max(1, (w + 1) // 2)
            for x in range(w):
                feather = x // 2
                rank = feather if f in ("north", "east") else nf - 1 - feather   # same layout seen from both sides
                cut = int(_h(rank, seed) * length_var) + int(slope * (nf - 1 - rank))
                for y in range(h):
                    yy = (h - 1 - y) if edge == "bottom" else y
                    from_tip = yy - cut
                    if from_tip < 0 or (from_tip == 0 and x % 2 == 1):
                        geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
                        continue
                    shaft = x % 2 == 0
                    k = 3 if shaft else 2
                    if bar_every and ((y + rank) // bar_every) % 2 == 1:
                        k -= 1
                    c = tip_ramp[1 if from_tip <= 1 else 2] if from_tip <= 2 else ramp[k]
                    geo.img.putpixel((fx + x, fy + y), c)
    return fn


class Model(me.Geo):
    """me.Geo plus per-cube rotation/pivot, mirrored UVs and plane helpers."""

    def cube(self, bone, origin, size, paint, inflate=0, rot=None, pivot=None, mirror=False):
        w, h, d = size
        # Box UV lays faces out with FLOORED sizes (Blockbench and GeckoLib both do), so paint the same layout.
        iw, ih, idd = (int(math.floor(v + 1e-6)) for v in size)
        if any(0 < v < 1 for v in size):
            raise SystemExit(f"{self.name}: cube size {size} has a side between 0 and 1 (no texture would map to it)")
        u, v = self._alloc(iw, ih, idd)
        c = {"origin": [round(o, 3) for o in origin], "size": list(size), "uv": [u, v]}
        if inflate:
            c["inflate"] = inflate
        if rot:
            c["rotation"] = list(rot)
            c["pivot"] = list(pivot if pivot else (origin[0] + w / 2, origin[1], origin[2] + d / 2))
        if mirror:
            c["mirror"] = True
        self.by_name[bone]["cubes"].append(c)
        paint(self, me.faces(u, v, iw, ih, idd))

    def plane(self, bone, origin, w, h, paint, rot=None, pivot=None):
        """Upright two-sided cutout plane (zero depth), facing north before rotation."""
        self.cube(bone, origin, (w, h, 0), paint, rot=rot, pivot=pivot)

    def tuft(self, bone, base, w, h, paint, turn=0):
        """Two crossed planes standing on base (x, y, z), like vanilla grass."""
        x, y, z = base
        for a in (45 + turn, -45 + turn):
            self.cube(bone, (x - w / 2, y, z), (w, h, 0), paint, rot=(0, a, 0), pivot=(x, y, z))

    def glowing(self, paint):
        """Paint fn wrapper: the cube is painted as usual and also copied into the glow mask, so it shines in the dark
        (GeckoLib AutoGlowingGeoLayer reads textures/entity/<name>_glowmask.png; decor layers read <id>_glow.png)."""
        def fn(geo, faces):
            paint(geo, faces)
            if getattr(geo, "glow_img", None) is None:
                from PIL import Image
                geo.glow_img = Image.new("RGBA", geo.img.size, (0, 0, 0, 0))
            for fx, fy, w, h in faces.values():
                for y in range(fy, fy + h):
                    for x in range(fx, fx + w):
                        geo.glow_img.putpixel((x, y), geo.img.getpixel((x, y)))
        return fn

    def write(self, anims, bounds=(4, 4)):
        super().write(anims)
        if getattr(self, "glow_img", None) is not None:
            self.glow_img.save(me.out("textures", "entity", self.name + "_glowmask.png"))
        import json
        p = me.out("geo", "entity", self.name + ".geo.json")
        geo = json.load(open(p))
        geo["minecraft:geometry"][0]["description"].update({"visible_bounds_width": bounds[0], "visible_bounds_height": bounds[1]})
        json.dump(geo, open(p, "w"), indent=1)


# ---- animation helpers -------------------------------------------------------------------------------------------

def wave(length, fn, steps=12):
    """Keyframes from fn(phase 0..2pi) -> [x, y, z], looping."""
    return {f"{length * i / steps:.4f}": [round(v, 2) for v in fn(2 * math.pi * i / steps)] for i in range(steps + 1)}


def osc(length, amp=(0, 0, 0), base=(0, 0, 0), phase=0.0, freq=1, steps=12):
    return wave(length, lambda p: [base[i] + amp[i] * math.sin(freq * p + phase) for i in range(3)], steps)


def keys(*pairs):
    """keys((t, [x, y, z]), ...) -> keyframe dict."""
    return {f"{t:.4f}": list(v) for t, v in pairs}
