"""Clean, readable mob texture painting (replaces the old random-noise fills).

Follows the Blockbench Minecraft style guide: a small hue-shifted ramp per material, light from above
(top faces brightest, sides darker towards the bottom, undersides darkest), and structure that means
something (feathers, fur strands, scales, stone plates) instead of random per-pixel noise.

A paint fn has the same shape as creatures.solid(): fn(geo, faces) where faces maps
top/bottom/north/south/east/west to (x, y, w, h) rects on geo.img.
"""
import colorsys

from make_skins import hexc


def _h(*vals):
    """Deterministic small hash -> 0..1 (stable pattern, not noise)."""
    n = 2166136261
    for v in vals:
        n = ((n ^ (int(v) & 0xFFFFFFFF)) * 16777619) & 0xFFFFFFFF
    return n / 0xFFFFFFFF


def ramp(base, steps=(-3, -2, -1, 0, 1, 2), hue_step=0.012, val_step=0.14):
    """Hue-shifted ramp around a base colour. Darker shades lean cool, lighter shades lean warm."""
    if isinstance(base, str):
        base = hexc(base)
    r, g, b = (c / 255 for c in base[:3])
    h, s, v = colorsys.rgb_to_hsv(r, g, b)
    out = {}
    for k in steps:
        # shift hue towards blue (0.66) when darker, towards yellow (0.16) when lighter
        target = 0.66 if k < 0 else 0.16
        d = target - h
        if d > 0.5:
            d -= 1
        if d < -0.5:
            d += 1
        shift = min(abs(d), hue_step * abs(k)) if s > 0.08 else 0
        hh = (h + (shift if d > 0 else -shift)) % 1
        ss = min(1, max(0, s + (0.05 * -k if k < 0 else -0.04 * k)))
        vv = min(1, max(0, v * (1 + val_step * k)))
        rr, gg, bb = colorsys.hsv_to_rgb(hh, ss, vv)
        out[k] = (round(rr * 255), round(gg * 255), round(bb * 255), 255)
    return out


def _clamp(k):
    return max(-3, min(2, k))


FACE_LIGHT = {"top": 1, "north": 0, "south": 0, "east": 0, "west": 0, "bottom": -2}


def _px(img, x, y, c):
    if 0 <= x < img.width and 0 <= y < img.height:
        img.putpixel((x, y), c)


def _base_level(face, yy, h):
    """Light level for a row of a face: sides get darker towards the bottom."""
    k = FACE_LIGHT[face]
    if face in ("north", "south", "east", "west") and h >= 3:
        t = yy / (h - 1)
        if t > 0.72:
            k -= 1
        if h >= 8 and t < 0.12:
            k += 1
    return k


def mat(base, pattern="flat", accent=None, alpha=255, rim=True, **opt):
    """Material paint fn.

    pattern: flat | feathers | fur | scales | plates | strands
    accent:  second colour used by some patterns (feather tips, scale edges)
    """
    rp = ramp(base)
    ac = ramp(accent) if accent else None

    def col(k, use_accent=False):
        c = (ac if use_accent and ac else rp)[_clamp(k)]
        return c[:3] + (alpha,)

    def fn(geo, faces):
        img = geo.img
        for face, (x, y, w, h) in faces.items():
            if w <= 0 or h <= 0:
                continue
            for yy in range(h):
                for xx in range(w):
                    k = _base_level(face, yy, h)
                    acc = False
                    k2, acc = _pattern(pattern, face, xx, yy, w, h, k, opt)
                    _px(img, x + xx, y + yy, col(k2, acc))
            if rim and face in ("north", "south", "east", "west") and h >= 4 and w >= 2:
                # dark contact line along the bottom edge of side faces
                for xx in range(w):
                    _px(img, x + xx, y + h - 1, col(_base_level(face, h - 1, h) - 1))
    return fn


def _pattern(p, face, x, y, w, h, k, opt):
    if p == "flat":
        return k, False
    if p == "feathers":
        # scalloped rows of feathers: each feather is 3 wide, rows 3 tall, alternate rows offset
        fh = opt.get("row", 3)
        fw = opt.get("width", 3)
        row = y // fh
        off = (fw // 2) * (row % 2)
        cx = (x + off) % fw
        cy = y % fh
        if cy == fh - 1:                      # feather tip row: darker except the centre
            return (k - 1 if cx != fw // 2 else k), opt.get("tips", False) and cx == fw // 2
        if cy == 0 and cx == fw // 2:         # small highlight at the root of the feather
            return k + 1, False
        return k, False
    if p == "fur":
        # vertical strands: every column has a darker strand segment at a stable offset
        seg = int(_h(x, 7, opt.get("seed", 0)) * 5)
        if (y + seg) % 5 == 0:
            return k - 1, False
        if (y + seg) % 5 == 2 and _h(x, y, 3) > 0.6:
            return k + 1, False
        return k, False
    if p == "scales":
        sw = opt.get("width", 4)
        row = y // 2
        off = (sw // 2) * (row % 2)
        cx = (x + off) % sw
        if y % 2 == 1 and cx in (0, sw - 1):
            return k - 1, False
        if y % 2 == 0 and cx == sw // 2:
            return k + 1, True
        return k, False
    if p == "plates":
        # irregular rock skin: big uneven cells, broken dark cracks, a light lip under each crack
        cw = opt.get("cell", 5)
        rowh = opt.get("cell_h", 4)
        row = y // rowh
        off = int(_h(row, 11, opt.get("seed", 0)) * cw)
        cx = (x + off) % cw
        cy = y % rowh
        broken = _h(x // 2, row, 17) > (0.55 if opt.get("rough", True) else 0.0)
        if cy == rowh - 1 and not (broken and opt.get("soft")):
            return k - 1, False
        if cx == cw - 1 and _h(row, x // cw, 23) > 0.4:
            return k - 1, False
        if cy == 0 and cx not in (0, cw - 1):
            return k + 1 if not opt.get("soft") else k, False
        return k, False
    if p == "strands":
        # hair: long vertical strands, alternate columns darker
        return (k - 1 if (x + int(_h(x, 3) * 2)) % 3 == 0 else k), False
    return k, False


def feather_plane(base, tip=None, bar=None, feather_w=2, ragged=True, tip_x=-1):
    """Paint fn for a zero-depth wing plane: hanging flight feathers with shafts and ragged tips.
    The top 3 rows are the covert feathers, then long feathers hang down, longest at the outer end
    tip_x: -1 if the wing tip points to model -x (right wing), +1 for +x (left wing)."""
    rp = ramp(base)
    tp = ramp(tip) if tip else rp
    bp = ramp(bar) if bar else None

    def fn(geo, faces):
        img = geo.img
        for face in ("north", "south"):
            x, y, w, h = faces[face]
            if w <= 0 or h <= 0:
                continue
            nfe = max(1, w // feather_w)
            for i in range(nfe):
                # feathers get longer towards the outside of the wing (the wing tip)
                t = i / max(1, nfe - 1)
                # north face: texture left is model +x; south face: texture left is model -x
                tip_on_left = (tip_x > 0) == (face == "north")
                outer = (1 - t) if tip_on_left else t
                length = int(h * (0.55 + 0.45 * outer)) - (1 if ragged and _h(i, 9) > 0.7 else 0)
                for yy in range(length):
                    for j in range(feather_w):
                        xx = i * feather_w + j
                        if xx >= w:
                            continue
                        k = 1 if yy < 3 else 0
                        if yy >= length - max(2, length // 4):
                            c = tp[_clamp(k - (1 if j == feather_w - 1 else 0))]
                        else:
                            c = rp[_clamp(k - (1 if j == feather_w - 1 else 0))]
                            if bp and yy > 3 and (yy - 3) % 4 == 0:
                                c = bp[0]
                        if j == 0 and yy > 2:
                            c = rp[_clamp(k + 1)] if yy < length - 1 else c   # shaft highlight
                        _px(img, x + xx, y + yy, c)
                # transparent below the feather end (cutout)
        for face in ("top", "bottom", "east", "west"):
            x, y, w, h = faces[face]
            for yy in range(h):
                for xx in range(w):
                    _px(img, x + xx, y + yy, rp[0])
    return fn


def detail(paint, *marks):
    """Wrap a paint fn and draw fixed pixels on a face afterwards.
    marks: (face, dx, dy, colour) with colour as hex or RGBA; negative dx/dy count from the far edge."""
    def fn(geo, faces):
        paint(geo, faces)
        for face, dx, dy, c in marks:
            x, y, w, h = faces[face]
            if isinstance(c, str):
                c = hexc(c)
            px = x + (dx if dx >= 0 else w + dx)
            py = y + (dy if dy >= 0 else h + dy)
            _px(geo.img, px, py, c)
    return fn


def membrane(base, bone_c, fingers=3, tip_x=-1, horizontal=False):
    """Paint fn for a zero-depth bat/dragon wing plane: membrane shaded darker toward the trailing edge,
    finger bones fanning from the root, scalloped (transparent) trailing edge between fingers."""
    rp = ramp(base)
    bc = ramp(bone_c)

    def fn(geo, faces):
        img = geo.img
        main = ("top", "bottom") if horizontal else ("north", "south")
        for face in main:
            x, y, w, h = faces[face]
            if w <= 0 or h <= 0:
                continue
            tip_on_left = (tip_x > 0) if horizontal else (tip_x > 0) == (face == "north")
            for xx in range(w):
                u = (w - 1 - xx) / max(1, w - 1) if tip_on_left else xx / max(1, w - 1)   # 0 root .. 1 tip
                for yy in range(h):
                    # scallops: between finger ends the edge curves up
                    ph = (u * fingers) % 1
                    cut = int((1 - abs(ph - 0.5) * 2) * min(3, h // 3))
                    if yy >= h - cut:
                        continue
                    k = 0 if yy < h // 2 else -1
                    c = rp[_clamp(k)]
                    # finger bones: lines from the root (top) out to the scallop points
                    for f in range(1, fingers + 1):
                        fx = f / fingers
                        if abs(u - fx * (yy + 1) / h) < 0.5 / max(1, w - 1) + 0.02:
                            c = bc[0]
                    if yy == 0:
                        c = bc[1]
                    _px(img, x + xx, y + yy, c)
        for face in faces:
            if face in main:
                continue
            x, y, w, h = faces[face]
            for yy in range(h):
                for xx in range(w):
                    _px(img, x + xx, y + yy, bc[0])
    return fn
