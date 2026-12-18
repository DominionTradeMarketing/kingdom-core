"""Warrior skill animations for Player Animator (the library Better Combat ships with).

Run from the repo root:  python tools/anim/make_warrior_anims.py
Writes src/main/resources/assets/kingdom_core/player_animations/warrior_<skill>.json

Each animation is a list of poses: (tick, easing, {part: {axis: radians}}).
A part axis that an animation uses anywhere but a pose leaves out is 0 in that pose,
so every pose reads as a whole body pose. After the last pose Player Animator blends
back to the normal (vanilla) pose over RETURN ticks.

Conventions (Minecraft's player model, checked against Player Animator 2.0.4):
  arm/leg pitch  negative = forward/up   (-1.57 = arm straight out in front, -3.1 = overhead)
  rightArm roll  positive = out to the side (leftArm: negative)
  arm yaw        on a raised arm, positive swings the hand to the player's right
  head pitch     positive = look down
  held sword     points forward from the hand, ~10 degrees below level (vanilla grip), so the
                 blade's angle comes from the arm pitch plus the body lean
  body           the whole model, pivoting at the hips:
                 pitch negative = lean forward, yaw = turn the whole player
The skills deal their damage on the cast tick, so every strike lands within ~4 ticks.
"""
import json
import math
import os
import sys

TAU = 2 * math.pi
RETURN = 6  # ticks to blend back to the vanilla pose

L, IN, OUT, INOUT = "LINEAR", "EASEINQUAD", "EASEOUTQUAD", "EASEINOUTQUAD"
OUT3 = "EASEOUTCUBIC"


def arms(rp=0.0, ry=0.0, rr=0.0, lp=0.0, ly=0.0, lr=0.0):
    return {"rightArm": {"pitch": rp, "yaw": ry, "roll": rr},
            "leftArm": {"pitch": lp, "yaw": ly, "roll": lr}}


def pose(*parts, **extra):
    out = {}
    for p in parts:
        for k, v in p.items():
            out.setdefault(k, {}).update(v)
    for k, v in extra.items():
        out.setdefault(k, {}).update(v)
    return out


def legs(r=0.0, l=0.0):
    return {"rightLeg": {"pitch": r}, "leftLeg": {"pitch": l}}


# --- the seven Warrior skills -------------------------------------------------

ANIMS = {}

# Charge: a 10-tick dash with hits along the way. Lean in, blade forward and low, running legs.
ANIMS["charge"] = ("Lean into a dash, blade low and forward", [
    (0, L, pose()),
    (3, OUT, pose(arms(rp=-0.45, ry=0.15, lp=0.7, lr=-0.25), legs(0.6, -0.7),
                  body={"pitch": -0.38}, head={"pitch": -0.35})),
    (7, INOUT, pose(arms(rp=-0.5, ry=0.15, lp=0.55, lr=-0.25), legs(-0.7, 0.6),
                    body={"pitch": -0.4}, head={"pitch": -0.38})),
    (11, INOUT, pose(arms(rp=-0.45, ry=0.15, lp=0.7, lr=-0.25), legs(0.6, -0.7),
                     body={"pitch": -0.38}, head={"pitch": -0.35})),
    (14, INOUT, pose(arms(rp=-0.3, lp=0.25, lr=-0.1), legs(0.15, -0.2),
                     body={"pitch": -0.12}, head={"pitch": -0.1})),
])

# Cleave: a wide two-handed sweep from the right to the left across the front arc.
# A held sword points forward from the hand, so low forward arms keep the blade level while
# the hands and the whole body swing it from the right side to the left.
ANIMS["cleave"] = ("Wide two-handed sweep across the front", [
    (0, L, pose()),
    (2, OUT, pose(arms(rp=-0.5, ry=0.95, lp=-0.6, ly=0.75), legs(0.2, -0.3),
                  body={"yaw": -0.7, "pitch": -0.05})),
    (5, IN, pose(arms(rp=-0.45, ry=-0.9, lp=-0.55, ly=-1.0), legs(0.25, -0.35),
                 body={"yaw": 0.65, "pitch": -0.1})),
    (7, OUT, pose(arms(rp=-0.4, ry=-1.15, lp=-0.45, ly=-1.2), legs(0.25, -0.35),
                  body={"yaw": 0.8, "pitch": -0.12})),
    (12, INOUT, pose(arms(rp=-0.3, ry=-0.5, lp=-0.2, ly=-0.4), legs(0.1, -0.15),
                     body={"yaw": 0.3, "pitch": -0.05})),
])

# War Cry: gather, then throw the chest out, raise the blade high and shout to the sky.
ANIMS["war_cry"] = ("Chest out, blade raised straight up, shout to the sky", [
    (0, L, pose()),
    (3, OUT, pose(arms(rp=0.55, rr=0.35, lp=0.55, lr=-0.35), body={"pitch": -0.12}, head={"pitch": 0.2})),
    (7, OUT3, pose(arms(rp=-2.1, ry=0.1, rr=0.25, lp=0.45, lr=-0.6), legs(0.1, -0.1),
                   body={"pitch": 0.2}, head={"pitch": -0.65})),
    (11, INOUT, pose(arms(rp=-2.2, ry=0.1, rr=0.2, lp=0.5, lr=-0.65), legs(0.1, -0.1),
                     body={"pitch": 0.22}, head={"pitch": -0.7})),
    (15, INOUT, pose(arms(rp=-2.05, ry=0.1, rr=0.28, lp=0.42, lr=-0.58), legs(0.1, -0.1),
                     body={"pitch": 0.19}, head={"pitch": -0.62})),
    (19, INOUT, pose(arms(rp=-2.15, ry=0.1, rr=0.22, lp=0.48, lr=-0.62), legs(0.1, -0.1),
                     body={"pitch": 0.21}, head={"pitch": -0.68})),
    (24, INOUT, pose(arms(rp=-1.2, rr=0.1, lp=0.15, lr=-0.2), body={"pitch": 0.05}, head={"pitch": -0.2})),
])

# Ground Slam: rear back with both hands overhead, then smash the ground in front.
ANIMS["ground_slam"] = ("Both hands overhead, then smash the ground", [
    (0, L, pose()),
    (3, OUT, pose(arms(rp=-3.0, rr=-0.2, lp=-2.9, lr=0.25), legs(0.15, -0.25),
                  body={"pitch": 0.22}, head={"pitch": -0.3})),
    (6, IN, pose(arms(rp=-0.3, rr=-0.1, lp=-0.25, lr=0.15), legs(0.45, -0.6),
                 body={"pitch": -0.5}, head={"pitch": 0.35})),
    (13, INOUT, pose(arms(rp=-0.28, rr=-0.1, lp=-0.23, lr=0.15), legs(0.42, -0.55),
                     body={"pitch": -0.46}, head={"pitch": 0.3})),
    (17, INOUT, pose(arms(rp=-0.4, lp=-0.3), legs(0.15, -0.2), body={"pitch": -0.15}, head={"pitch": 0.1})),
])

# Rage: hunch and clench, then rear up, flex both fists down and out and roar, shaking with it.
ANIMS["rage"] = ("Clench, rear up and roar, shaking with rage", [
    (0, L, pose()),
    (3, OUT, pose(arms(rp=-0.9, ry=-0.5, lp=-0.9, ly=0.5), legs(0.15, -0.15),
                  body={"pitch": -0.35}, head={"pitch": 0.15})),
    (7, OUT3, pose(arms(rp=0.25, rr=0.75, lp=0.25, lr=-0.75), legs(0.1, -0.1),
                   body={"pitch": 0.25}, head={"pitch": -0.75})),
    (10, INOUT, pose(arms(rp=0.2, rr=0.7, lp=0.2, lr=-0.7), legs(0.1, -0.1),
                     body={"pitch": 0.25, "roll": 0.04}, head={"pitch": -0.72, "yaw": 0.12})),
    (13, INOUT, pose(arms(rp=0.28, rr=0.78, lp=0.28, lr=-0.78), legs(0.1, -0.1),
                     body={"pitch": 0.25, "roll": -0.04}, head={"pitch": -0.78, "yaw": -0.12})),
    (16, INOUT, pose(arms(rp=0.2, rr=0.7, lp=0.2, lr=-0.7), legs(0.1, -0.1),
                     body={"pitch": 0.25, "roll": 0.04}, head={"pitch": -0.72, "yaw": 0.12})),
    (19, INOUT, pose(arms(rp=0.28, rr=0.78, lp=0.28, lr=-0.78), legs(0.1, -0.1),
                     body={"pitch": 0.25, "roll": -0.04}, head={"pitch": -0.78, "yaw": -0.12})),
    (25, INOUT, pose(arms(rr=0.25, lr=-0.25), body={"pitch": 0.05}, head={"pitch": -0.2})),
])

# Whirlwind: 3 s of spinning, one full turn per hit (hits every 10 ticks, 6 hits).
# Body yaw counts up from -6 turns to exactly 0, so the hand-back to vanilla never unwinds the spin.
SPIN_TURNS = 6
SPIN_TICKS = 60
_spin_arms = pose(arms(ry=1.57, rr=0.5, lp=-0.1, lr=-0.9), legs(0.12, -0.18), head={"pitch": 0.1})
_whirl = [(0, L, pose(body={"yaw": -SPIN_TURNS * TAU}))]
_whirl.append((4, IN, pose(_spin_arms, body={"yaw": -SPIN_TURNS * TAU + TAU * 0.25, "pitch": -0.08})))
for t in range(10, SPIN_TICKS - 5, 5):
    _whirl.append((t, L, pose(_spin_arms, body={"yaw": -SPIN_TURNS * TAU + TAU * t / 10 - TAU * 0.35, "pitch": -0.08})))
_whirl.append((SPIN_TICKS - 4, L, pose(_spin_arms, body={"yaw": -TAU * 0.4 - 0.4, "pitch": -0.08})))
_whirl.append((SPIN_TICKS, OUT, pose(arms(rp=-0.2, rr=0.3, lr=-0.3), body={"yaw": 0.0})))
ANIMS["whirlwind"] = ("Blade held straight out to the side, spinning for the whole 3 seconds", _whirl)

# Earthshatter: blade up over the head, then a hard two-handed strike into the ground that
# starts the shockwave (it travels 1 block a tick for 12 ticks), held while it rolls out.
ANIMS["earthshatter"] = ("Two-handed downward strike that splits the ground", [
    (0, L, pose()),
    (2, OUT, pose(arms(rp=-3.05, rr=-0.15, lp=-2.95, lr=0.2), legs(0.1, -0.15),
                  body={"pitch": 0.15}, head={"pitch": -0.25})),
    (4, IN, pose(arms(rp=0.05, rr=-0.1, lp=0.1, lr=0.12), legs(0.6, -0.75),
                 body={"pitch": -0.6}, head={"pitch": 0.45})),
    (15, INOUT, pose(arms(rp=0.03, rr=-0.1, lp=0.08, lr=0.12), legs(0.58, -0.72),
                     body={"pitch": -0.57}, head={"pitch": 0.2})),
    (19, INOUT, pose(arms(rp=-0.3, lp=-0.2), legs(0.15, -0.2), body={"pitch": -0.15})),
])

SKILLS = ["charge", "cleave", "war_cry", "ground_slam", "rage", "whirlwind", "earthshatter"]
assert sorted(ANIMS) == sorted(SKILLS)


# --- building the files and sampling them (for previews) ----------------------

def used_axes(poses):
    axes = {}
    for _, _, p in poses:
        for part, ax in p.items():
            axes.setdefault(part, set()).update(ax)
    return {k: sorted(v) for k, v in axes.items()}


def full_poses(poses):
    axes = used_axes(poses)
    return [(t, e, {part: {a: p.get(part, {}).get(a, 0.0) for a in ax} for part, ax in axes.items()})
            for t, e, p in poses]


def to_json(skill):
    desc, poses = ANIMS[skill]
    poses = full_poses(poses)
    end = poses[-1][0]
    moves = [{"tick": t, "easing": e, "turn": 0, part: {a: round(v, 4) for a, v in ax.items()}}
             for t, e, p in poses for part, ax in sorted(p.items())]
    return {
        "name": "warrior_" + skill,
        "author": "Kingdom Core",
        "description": desc,
        "emote": {
            "isLoop": "false", "returnTick": 0, "beginTick": 0, "endTick": end, "stopTick": end + RETURN,
            "degrees": False, "easeBeforeKeyframe": True, "moves": moves,
        },
    }


def ease(name, f):
    name = name.upper().replace("EASE", "")
    if name == "LINEAR": return f
    if name == "INQUAD": return f * f
    if name == "OUTQUAD": return 1 - (1 - f) ** 2
    if name == "INOUTQUAD": return 2 * f * f if f < 0.5 else 1 - (-2 * f + 2) ** 2 / 2
    if name == "OUTCUBIC": return 1 - (1 - f) ** 3
    raise ValueError(name)


def sample(skill, tick):
    """Part rotations at a (fractional) tick the way Player Animator plays them:
    lerp between keyframes using the later keyframe's easing, hold the last pose until
    endTick, then blend to the vanilla pose (0 here) by stopTick."""
    data = to_json(skill)["emote"]
    end, stop = data["endTick"], data["stopTick"]
    tracks = {}
    for m in data["moves"]:
        for part, ax in m.items():
            if isinstance(ax, dict):
                for a, v in ax.items():
                    tracks.setdefault((part, a), []).append((m["tick"], v, m["easing"]))
    out = {}
    for (part, a), kfs in tracks.items():
        kfs = kfs + [(end, kfs[-1][1], L)] if kfs[-1][0] < end else kfs
        kfs = kfs + [(stop, 0.0, INOUT)]
        val = kfs[-1][1] if tick >= stop else kfs[0][1]
        for (t0, v0, _), (t1, v1, e1) in zip(kfs, kfs[1:]):
            if t0 <= tick < t1:
                val = v0 + (v1 - v0) * ease(e1, (tick - t0) / (t1 - t0))
                break
        out.setdefault(part, {})[a] = val
    return out, stop


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    out = os.path.join(os.path.abspath(root), "src", "main", "resources", "assets", "kingdom_core", "player_animations")
    if os.name == "nt":
        out = "\\\\?\\" + out  # long Windows paths
    os.makedirs(out, exist_ok=True)
    for skill in SKILLS:
        path = os.path.join(out, "warrior_" + skill + ".json")
        with open(path, "w", newline="\n") as f:
            json.dump(to_json(skill), f, indent=1)
            f.write("\n")
        print("wrote", os.path.basename(path))


if __name__ == "__main__":
    main()
