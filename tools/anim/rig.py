"""A tiny rig for Player Animator files: easing, matrices, a sampler that plays a file the way
Player Animator 2.0.4 does, and the helpers the Warrior generator bakes its poses with.

Model space is Minecraft's player model: pixels, y down, the face looks toward -z, +x is the
player's left. A part's rotation is Rz(roll) * Ry(yaw) * Rx(pitch) about its pivot (absolute x/y/z).
"body" (alias "torso" in version-1 files) moves the whole model in render space: blocks, y up,
rotating about a point 0.7 above the feet: translate(x, y + 0.7, z) * Rz * Ry * Rx * translate(0, -0.7, 0).
"""
import math

TAU = 2 * math.pi
PARTS = ["head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg", "rightItem"]
AXES = ["pitch", "yaw", "roll", "x", "y", "z"]
DEFAULT_POS = {"head": (0.0, 0.0, 0.0), "body": (0.0, 0.0, 0.0), "rightArm": (-5.0, 2.0, 0.0),
               "leftArm": (5.0, 2.0, 0.0), "rightLeg": (-1.9, 12.0, 0.1), "leftLeg": (1.9, 12.0, 0.1),
               "rightItem": (0.0, 0.0, 0.0)}
# Player Animator applies rightItem in ItemInHandLayer.renderArmWithItem right before the item is drawn:
# after vanilla's Rx(-90) Ry(180) and its move to the grip, so it turns the item about the grip, in the
# item's own axes (Rz(roll) Ry(yaw) Rx(pitch)), and moves it in those axes in pixels. ITEM_BASIS takes
# item axes to arm axes (item x = -arm x, item y = -arm z, item z = -arm y); HAND is the grip point in
# arm space, in pixels, for previews.
HAND = (-1.0, 10.0, -2.0)
MODEL_SCALE = 0.9375  # the player renderer shrinks the model to 15/16
HIP = 0.7             # body rotation pivot, blocks above the feet


def default(part, axis):
    if axis in ("x", "y", "z"):
        return DEFAULT_POS.get(part, (0.0, 0.0, 0.0))["xyz".index(axis)]
    return 0.0


# --- easing (names as Player Animator parses them: optional EASE prefix) --------------------

def ease(name, f):
    n = (name or "LINEAR").upper()
    if n.startswith("EASE"):
        n = n[4:]
    if n in ("LINEAR", "CATMULLROM"):
        return f
    if n == "CONSTANT":
        return 0.0
    if n.startswith("INOUT"):
        kind, fn = "INOUT", n[5:]
    elif n.startswith("IN"):
        kind, fn = "IN", n[2:]
    else:
        kind, fn = "OUT", n[3:]
    base = {"SINE": lambda x: 1 - math.cos(x * math.pi / 2), "QUAD": lambda x: x ** 2,
            "CUBIC": lambda x: x ** 3, "QUART": lambda x: x ** 4, "QUINT": lambda x: x ** 5,
            "EXPO": lambda x: 0.0 if x == 0 else 2 ** (10 * x - 10),
            "CIRC": lambda x: 1 - math.sqrt(max(0.0, 1 - x * x)),
            "BACK": lambda x: x * x * (2.70158 * x - 1.70158)}[fn]
    if kind == "IN":
        return base(f)
    if kind == "OUT":
        return 1 - base(1 - f)
    return base(2 * f) / 2 if f < 0.5 else 1 - base(2 - 2 * f) / 2


# --- 3x3 matrices --------------------------------------------------------------------------

def mm(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def mv(a, v):
    return [sum(a[i][k] * v[k] for k in range(3)) for i in range(3)]


def tr(a):
    return [[a[j][i] for j in range(3)] for i in range(3)]


def rx(t):
    c, s = math.cos(t), math.sin(t)
    return [[1, 0, 0], [0, c, -s], [0, s, c]]


def ry(t):
    c, s = math.cos(t), math.sin(t)
    return [[c, 0, s], [0, 1, 0], [-s, 0, c]]


def rz(t):
    c, s = math.cos(t), math.sin(t)
    return [[c, -s, 0], [s, c, 0], [0, 0, 1]]


def rot(pitch, yaw, roll):
    return mm(mm(rz(roll), ry(yaw)), rx(pitch))


def item_turn(pitch, yaw, roll):
    """A turn of the held item about the grip given in arm axes -> rightItem (pitch, yaw, roll)."""
    b = ITEM_BASIS
    return euler(mm(mm(tr(b), rot(pitch, yaw, roll)), b))


def euler(m):
    """(pitch, yaw, roll) with m = Rz(roll) Ry(yaw) Rx(pitch)."""
    yaw = math.asin(max(-1.0, min(1.0, -m[2][0])))
    pitch = math.atan2(m[2][1], m[2][2])
    roll = math.atan2(m[1][0], m[0][0])
    return pitch, yaw, roll


ITEM_BASIS = mm(rx(-math.pi / 2), ry(math.pi))
S = [[-1, 0, 0], [0, -1, 0], [0, 0, 1]]  # model axes <-> render axes


def body_in_model(b):
    """The body's render-space rotation expressed on model axes."""
    return mm(mm(S, rot(b["pitch"], b["yaw"], b["roll"])), S)


def to_render(p_model, b):
    """A model-space point (pixels) to render space (blocks, y up, feet at 0), body applied."""
    r = mv(S, [c * MODEL_SCALE / 16 for c in p_model])
    r[1] += 1.501 * MODEL_SCALE
    rb = rot(b["pitch"], b["yaw"], b["roll"])
    q = mv(rb, [r[0], r[1] - HIP, r[2]])
    return [q[0] + b["x"], q[1] + HIP + b["y"], q[2] + b["z"]]


def foot_low(state, b):
    """Lowest render-space height of either foot's sole corners."""
    low = 9.0
    for leg in ("rightLeg", "leftLeg"):
        s = state[leg]
        m = rot(s["pitch"], s["yaw"], s["roll"])
        for cx in (-2, 2):
            for cz in (-2, 2):
                p = mv(m, [cx, 12, cz])
                low = min(low, to_render([p[0] + s["x"], p[1] + s["y"], p[2] + s["z"]], b)[1])
    return low


# --- playing a Player Animator file --------------------------------------------------------

def tracks_of(emote):
    tracks = {}
    for m in emote["moves"]:
        for part, ax in m.items():
            if isinstance(ax, dict):
                part = "body" if part == "torso" else part
                for a, v in ax.items():
                    tracks.setdefault((part, a), []).append((m["tick"], float(v), m.get("easing", "LINEAR")))
    for k in tracks:
        tracks[k].sort(key=lambda kf: kf[0])
    return tracks


def sample_emote(emote, tick, tracks=None):
    """Every part axis at a (fractional) tick: from the vanilla value at tick 0 to the first
    keyframe, keyframe to keyframe, hold the last until endTick, then back to vanilla by stopTick.
    easeBeforeKeyframe true: a segment eases with its later keyframe's easing, else its earlier one's."""
    tracks = tracks or tracks_of(emote)
    end, stop = emote["endTick"], emote.get("stopTick", emote["endTick"] + 1)
    before = emote.get("easeBeforeKeyframe", False)
    out = {p: {a: default(p, a) for a in AXES} for p in PARTS}
    for (part, a), kfs in tracks.items():
        if part not in out:
            continue
        d = default(part, a)
        kf = list(kfs)
        if kf[0][0] > 0:
            kf.insert(0, (0, d, "LINEAR"))
        if kf[-1][0] < end:
            kf.append((end, kf[-1][1], "LINEAR"))
        kf.append((stop, d, "EASEINOUTQUAD"))
        val = kf[-1][1] if tick >= kf[-1][0] else kf[0][1]
        for (t0, v0, e0), (t1, v1, e1) in zip(kf, kf[1:]):
            if t0 <= tick < t1:
                val = v0 + (v1 - v0) * ease(e1 if before else e0, (tick - t0) / (t1 - t0))
                break
        out[part][a] = val
    return out
