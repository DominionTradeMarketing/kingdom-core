"""Warrior skill animations for Player Animator (the library Better Combat ships with).

Run from the repo root:  python tools/anim/make_warrior_anims.py
Writes src/main/resources/assets/kingdom_core/player_animations/warrior_<skill>.json

How it works: each skill is a few hand-posed keys (tick, easing, pose). The generator plays them
through a small rig (rig.py) and writes one keyframe per tick, so it can add what hand keys can't:
  - planted feet: hips turn and lean while the legs keep their place on the ground, so a twist or a
    bend happens at the waist instead of tilting the whole player like a plank (Better Combat's
    animations do the same by counter-turning the legs)
  - ground contact: the hips drop so the lowest foot stays on the ground in lunges and wide stances,
    and "lift" makes real hops
  - springs: the head and the free arm chase their posed angle on a spring, so they lag, overshoot
    and settle by themselves (overlapping action)
  - shake: a tremor for roars, impacts and grinding the blade into the ground
Skill damage lands on the cast tick, so every strike lands within ~4 ticks.

Pose channels (radians, pixels, blocks):
  hips      pitch (negative = lean forward), yaw (twist; feet stay planted), roll, x/z (blocks, z
            negative = forward), lift (blocks off the ground), plant (1 = feet keep facing forward,
            0 = legs turn with the hips, for the Whirlwind spin)
  rightArm/leftArm  pitch (negative = forward/up, -3.1 = overhead), yaw, roll (out to the side:
            right +, left -), dx/dy/dz shoulder offset in pixels (dy negative = up, dz negative = forward)
  rightLeg/leftLeg  pitch (negative = foot forward), yaw, roll (out: right +, left -), in the ground's
            frame (the hips' lean and twist are taken out); dy (negative = lift the foot), dz
  head      pitch (positive = look down), yaw, roll; head_follow says how much the head turns with the
            hips (0 = eyes stay on the target)
  shake     tremor strength 0..1
  sword     pitch/yaw/roll of the held sword, turned about the grip so the hilt stays in the fist
            (pitch 1.4 = the blade runs straight on out of the fist along the arm, for one-handed thrusts)
A sword in the right hand points forward from the hand (~10 degrees down when the arm hangs), so
the blade tilts up by however far the arm swings forward in the world: forward swing = -armPitch + hipsPitch.
"""
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rig  # noqa: E402

TAU = rig.TAU
RETURN = 6        # ticks to blend back to the vanilla pose
SUB = 10          # spring sub-steps per tick

L = "LINEAR"
IN, OUT, INOUT = "EASEINQUAD", "EASEOUTQUAD", "EASEINOUTQUAD"
IN3, OUT3 = "EASEINCUBIC", "EASEOUTCUBIC"
IN4, OUT4 = "EASEINQUART", "EASEOUTQUART"
SNAP = "EASEOUTEXPO"
SINE = "EASEINOUTSINE"


def hips(pitch=0.0, yaw=0.0, roll=0.0, x=0.0, z=0.0, lift=0.0, plant=1.0):
    return {"hips": dict(pitch=pitch, yaw=yaw, roll=roll, x=x, z=z, lift=lift, plant=plant)}


def R(pitch=0.0, yaw=0.0, roll=0.0, dx=0.0, dy=0.0, dz=0.0):
    return {"rightArm": dict(pitch=pitch, yaw=yaw, roll=roll, dx=dx, dy=dy, dz=dz)}


def Lf(pitch=0.0, yaw=0.0, roll=0.0, dx=0.0, dy=0.0, dz=0.0):
    return {"leftArm": dict(pitch=pitch, yaw=yaw, roll=roll, dx=dx, dy=dy, dz=dz)}


def legs(r=0.0, l=0.0, rr=0.0, lr=0.0, rdy=0.0, ldy=0.0, rdz=0.0, ldz=0.0, ry=0.0, ly=0.0):
    return {"rightLeg": dict(pitch=r, roll=rr, yaw=ry, dy=rdy, dz=rdz),
            "leftLeg": dict(pitch=l, roll=lr, yaw=ly, dy=ldy, dz=ldz)}


def head(pitch=0.0, yaw=0.0, roll=0.0):
    return {"head": dict(pitch=pitch, yaw=yaw, roll=roll)}


def shake(s):
    return {"fx": dict(shake=s)}


def sword(pitch=0.0, yaw=0.0, roll=0.0):
    return {"sword": dict(pitch=pitch, yaw=yaw, roll=roll)}


def P(*parts):
    out = {}
    for p in parts:
        for k, v in p.items():
            out.setdefault(k, {}).update(v)
    return out


class Anim:
    def __init__(self, desc, keys, springs=None, head_follow=(0.6, 0.4), shake_parts=None):
        self.desc, self.keys = desc, keys
        self.springs = springs if springs is not None else {"head": (4.5, 0.42), "leftArm": (5.5, 0.45)}
        self.head_follow = head_follow   # (yaw, pitch): how much the head turns/leans with the hips
        self.shake_parts = shake_parts


ANIMS = {}

# --- Charge: a 10-tick dash with hits along the way --------------------------------------------
# A one-handed dash: coil with the blade drawn back, then burst forward low in a long stride, sword arm
# straight out ahead with the blade turned to run on from the fist (sword pitch ~1.4) so the point
# leads, the free arm flung back for balance. The front foot plants for a final reaching thrust,
# the body rocks on past it, and the arm comes down with the blade still held level, point forward.
def _dash_arm(lean, reach=1.45, dz=-2.0):
    """Sword arm held out in front: reach = how far it swings forward in the world (pi/2 = level)."""
    return P(R(pitch=lean - reach, yaw=-0.04, roll=0.04, dz=dz, dy=-0.5), sword(pitch=1.4))


ANIMS["charge"] = Anim("Coil, then a low one-handed dash with the sword thrust out ahead, plant and reach", [
    (0, L, P()),
    (1, OUT, P(hips(pitch=-0.3, yaw=-0.25, z=0.04), R(pitch=0.65, yaw=0.25, roll=0.1, dz=2), sword(pitch=0.6),
               Lf(pitch=-0.85, yaw=-0.25, roll=-0.1), legs(0.4, -0.4, 0.06, -0.06), head(pitch=0.15))),
    # the dash: three scissoring strides, body bobbing and rolling with them, free arm pumping
    # against the legs, the sword arm held dead steady out in front
    *[(t, OUT4 if t == 3 else L, P(
        hips(pitch=-0.78 - 0.03 * (i % 2), yaw=0.12, roll=0.05 * (1 if i % 2 == 0 else -1),
             z=-0.12 - 0.02 * i, lift=0.06 if i % 2 == 0 else 0.015),
        _dash_arm(-0.78 - 0.03 * (i % 2), dz=-2.0 - 0.15 * i),
        Lf(pitch=1.3 if i % 2 == 0 else 0.35, yaw=0.1, roll=-0.4),
        legs(1.0, -1.0, 0.04, -0.06, ldy=-1.8) if i % 2 == 0 else legs(-0.85, 0.95, 0.04, -0.06, rdy=-1.8),
        head(pitch=-0.5))) for i, t in enumerate((3, 6, 9))],
    # plant: the front foot lands, the hips drive on and the arm reaches to full length
    (11, OUT4, P(hips(pitch=-0.6, yaw=0.18, roll=-0.03, z=-0.32), _dash_arm(-0.6, reach=1.5, dz=-4.5),
                 Lf(pitch=1.0, yaw=0.15, roll=-0.55, dz=1.5), legs(0.85, -0.9, 0.05, -0.08, ldz=-1.5),
                 head(pitch=-0.35), shake(0.3))),
    (13, OUT, P(hips(pitch=-0.66, yaw=0.2, roll=-0.03, z=-0.37), _dash_arm(-0.66, reach=1.52, dz=-5),
                Lf(pitch=1.05, yaw=0.15, roll=-0.6, dz=1.5), legs(0.85, -0.9, 0.05, -0.08, ldz=-1.5),
                head(pitch=-0.38))),
    (17, SINE, P(hips(pitch=-0.18, yaw=0.05, z=-0.1), R(pitch=-0.9, yaw=-0.1, dz=-1), sword(pitch=0.68),
                 Lf(pitch=0.3, roll=-0.25), legs(0.3, -0.35, 0.03, -0.04), head(pitch=-0.05))),
    (21, SINE, P(hips(pitch=-0.03), R(pitch=-0.3), sword(pitch=0.22), Lf(pitch=0.05, roll=-0.08), legs(0.08, -0.08))),
], head_follow=(0.6, 0.15))

# --- Cleave: one wide, flat, two-handed sweep from the right across the whole front ---------------
# Built from a continuous curve instead of a few poses so the swing never stalls: a quick wind-up to
# the right, then the blade (turned to run straight out of the fists) sweeps a big flat arc around
# the warrior with an S-shaped speed curve, fastest as it crosses the front. The hips lead the arms
# by half a tick, the weight rolls from the right foot to the left, and the follow-through carries
# on past the left, drifts a touch further and unwinds.
def _smoother(u):
    u = max(0.0, min(1.0, u))
    return u * u * u * (u * (6 * u - 15) + 10)


def _lerp(a, b, f):
    return a + (b - a) * f


def _cleave_pose(t):
    wind = _smoother(t / 2.4)                                # wind-up to the right
    hip = _smoother((t - 1.9) / 3.8)                         # the hips fire first...
    arm = _smoother((t - 2.4) / 3.8)                         # ...the arms half a tick behind
    drift = _smoother((t - 5.8) / 1.6)                       # follow-through drifts on a little
    drop = _smoother((t - 6.8) / 4.0)                        # then the arms come down...
    back = _smoother((t - 7.6) / 7.0)                        # ...while the body unwinds to rest
    hy = _lerp(-0.95 * wind, 1.0, hip) + 0.1 * drift
    hp = _lerp(-0.1 * wind, -0.24, hip)
    hr = _lerp(0.06 * wind, -0.08, hip)
    hx = _lerp(0.05 * wind, -0.06, hip)                      # weight: right foot -> left foot
    th = _lerp(1.05 * wind, -1.15, arm) - 0.1 * drift        # sweep angle of the hands
    reach = _lerp(_lerp(0.3, 1.5, wind), 1.4, arm)           # arm swing forward (pi/2 = level)
    reach = _lerp(reach, 0.25, drop)
    sw = _lerp(1.4 * wind, 1.4, arm) * (1 - drop)
    hy, hp, hr, hx = (v * (1 - back) for v in (hy, hp, hr, hx))
    th = th * (1 - back)
    stance = wind if t < 7.6 else 1 - back
    return P(hips(pitch=hp, yaw=hy, roll=hr, x=hx),
             R(pitch=hp - reach, yaw=th - 0.35, roll=0.05, dz=-1.5 * stance),
             Lf(pitch=hp - reach + 0.05, yaw=th + 0.4, roll=-0.05, dx=-1.0 * stance, dz=-1.0 * stance),
             sword(pitch=sw), legs(0.4 * stance, -0.4 * stance, 0.14 * stance, -0.14 * stance, ldz=-1.5 * stance),
             head(pitch=0.08 * stance), shake(0.45 * max(0.0, 1 - abs(t - 4.3) / 1.5)))


ANIMS["cleave"] = Anim("Wind right, then one wide flat two-handed sweep across the whole front, follow through",
                       [(t, L, _cleave_pose(t)) for t in range(0, 17)],
                       springs={"head": (4.5, 0.42)}, head_follow=(0.3, 0.3), shake_parts=("head",))

# --- War Cry: draw a breath, then explode: arched back, blade to the sky, fist out, roar ------------
ANIMS["war_cry"] = Anim("Hunch and draw breath, then arch back with the blade to the sky and roar", [
    (0, L, P()),
    (3, OUT, P(hips(pitch=-0.45), R(pitch=-0.5, yaw=-0.75, dz=-0.5, dy=1), Lf(pitch=-0.5, yaw=0.75, dz=-0.5, dy=1),
               legs(0.3, -0.3, 0.12, -0.12), head(pitch=0.45))),
    (5, SNAP, P(hips(pitch=0.4, lift=0.06), R(pitch=-1.95, yaw=0.1, roll=0.12, dy=-1.5),
                Lf(pitch=-0.55, roll=-1.45, dy=-1), legs(0.35, -0.3, 0.3, -0.3), head(pitch=-1.0), shake(0.4))),
    (7, OUT, P(hips(pitch=0.48, lift=0.02), R(pitch=-2.05, yaw=0.1, roll=0.12, dy=-1.8),
               Lf(pitch=-0.6, roll=-1.55, dy=-1.2), legs(0.35, -0.3, 0.32, -0.32), head(pitch=-1.05), shake(1.0))),
    (10, SINE, P(hips(pitch=0.36), R(pitch=-1.95, yaw=0.1, roll=0.15, dy=-1.5),
                 Lf(pitch=-0.5, roll=-1.4, dy=-1), legs(0.35, -0.3, 0.3, -0.3), head(pitch=-0.95), shake(0.9))),
    (20, SINE, P(hips(pitch=0.32), R(pitch=-1.9, yaw=0.1, roll=0.18, dy=-1.3),
                 Lf(pitch=-0.45, roll=-1.3, dy=-0.8), legs(0.35, -0.3, 0.3, -0.3), head(pitch=-0.9), shake(0.7))),
    (25, INOUT, P(hips(pitch=0.05), R(pitch=-1.0, roll=0.1), Lf(pitch=-0.1, roll=-0.35),
                  legs(0.12, -0.1, 0.1, -0.1), head(pitch=-0.2))),
    (29, SINE, P(R(pitch=-0.45), Lf(roll=-0.1), legs(0.02, -0.02), head())),
], head_follow=(0.6, 0.6))

# --- Ground Slam: hop up with the blade behind the head, come down and bury it -------------------
ANIMS["ground_slam"] = Anim("Hop with the blade behind the head, crash down and slam it into the ground", [
    (0, L, P()),
    (2, OUT3, P(hips(pitch=0.32, lift=0.14), R(pitch=-3.45, roll=-0.15, dy=-1.5), Lf(pitch=-3.35, roll=0.15, dy=-1.5),
                legs(0.25, -0.45, rdy=-1, ldy=-2), head(pitch=-0.35))),
    (3, SINE, P(hips(pitch=0.4, lift=0.19), R(pitch=-3.7, roll=-0.15, dy=-1.8), Lf(pitch=-3.6, roll=0.15, dy=-1.8),
                legs(0.3, -0.5, rdy=-1.5, ldy=-2.5), head(pitch=-0.4))),
    # crash down: accelerating, the deepest bend, blade driven into the ground in front
    (5, IN4, P(hips(pitch=-1.0, z=-0.2), R(pitch=-0.05, roll=-0.08, dz=-1), Lf(pitch=0.0, roll=0.1, dz=-1),
               legs(0.65, -0.85, 0.12, -0.16, ldz=-1.5), head(pitch=0.25), shake(1.0))),
    (7, OUT, P(hips(pitch=-0.86, z=-0.17), R(pitch=-0.35, roll=-0.1), Lf(pitch=-0.3, roll=0.12),
               legs(0.6, -0.8, 0.12, -0.16, ldz=-1.5), head(pitch=0.1), shake(0.4))),
    (10, SINE, P(hips(pitch=-0.94, z=-0.19), R(pitch=-0.22, roll=-0.1), Lf(pitch=-0.18, roll=0.12),
                 legs(0.62, -0.82, 0.12, -0.16, ldz=-1.5), head(pitch=0.08))),
    (14, INOUT, P(hips(pitch=-0.3, z=-0.05), R(pitch=-0.75), Lf(pitch=-0.55),
                  legs(0.25, -0.3, 0.05, -0.06, ldz=-0.5), head(pitch=0.0))),
    (18, SINE, P(hips(pitch=-0.04), R(pitch=-0.4), Lf(pitch=-0.2), legs(0.04, -0.04))),
], head_follow=(0.6, 0.45))

# --- Rage: coil up shaking, then explode into a roar, fists flung down and out --------------------
ANIMS["rage"] = Anim("Coil up shaking, then explode upright and roar, fists flung down and out", [
    (0, L, P()),
    (3, OUT3, P(hips(pitch=-0.6), R(pitch=-1.15, yaw=-0.75, dz=-1, dy=1), Lf(pitch=-1.15, yaw=0.75, dz=-1, dy=1),
                legs(0.3, -0.3, 0.18, -0.18), head(pitch=0.4), shake(0.3))),
    (6, SINE, P(hips(pitch=-0.66), R(pitch=-1.25, yaw=-0.85, dz=-1, dy=1.2), Lf(pitch=-1.25, yaw=0.85, dz=-1, dy=1.2),
                legs(0.32, -0.32, 0.2, -0.2), head(pitch=0.45), shake(0.55))),
    (8, SNAP, P(hips(pitch=0.42, lift=0.05), R(pitch=0.6, roll=0.95, dy=-1.5, dz=1), Lf(pitch=0.6, roll=-0.95, dy=-1.5, dz=1),
                legs(0.3, -0.3, 0.3, -0.3), head(pitch=-1.05), shake(1.0))),
    (10, OUT, P(hips(pitch=0.5), R(pitch=0.65, roll=1.05, dy=-1.8, dz=1), Lf(pitch=0.65, roll=-1.05, dy=-1.8, dz=1),
                legs(0.3, -0.3, 0.32, -0.32), head(pitch=-1.1), shake(1.0))),
    (21, SINE, P(hips(pitch=0.38), R(pitch=0.55, roll=0.9, dy=-1.4, dz=1), Lf(pitch=0.55, roll=-0.9, dy=-1.4, dz=1),
                 legs(0.3, -0.3, 0.3, -0.3), head(pitch=-0.95), shake(0.6))),
    (26, INOUT, P(hips(pitch=-0.18), R(pitch=0.05, roll=0.35), Lf(pitch=0.05, roll=-0.35),
                  legs(0.1, -0.1, 0.08, -0.08), head(pitch=0.2))),
    (30, SINE, P(R(roll=0.1), Lf(roll=-0.1), legs(0.02, -0.02))),
], head_follow=(0.6, 0.55))

# --- Whirlwind: 3 s of spinning, one full turn per hit (hits every 10 ticks, 6 hits) ---------------
# Feet planted, the torso winds the other way; then the feet come free and the whole warrior spins,
# stepping and leaning into the turn with the blade straight out. Body yaw counts up to exactly 0 so
# the hand-back to vanilla never unwinds the spin; the end overshoots past the front with the feet
# planted again, then unwinds.
SPIN_TURNS, SPIN_TICKS = 6, 60
_Y0 = -SPIN_TURNS * TAU
_spin_arms = P(R(pitch=-0.15, yaw=1.45, roll=0.65, dy=-0.5), Lf(pitch=-0.35, roll=-1.3, dy=-0.5))


def _spin(t, i):
    step = 1 if i % 2 else -1
    return P(hips(pitch=-0.28, yaw=_Y0 + TAU * t / 10 - TAU * 0.35, roll=0.12, lift=0.03 if i % 2 else 0.0, plant=0.0),
             _spin_arms, legs(0.35 * step, -0.35 * step, 0.1, -0.1, rdy=-2 if step > 0 else 0, ldy=0 if step > 0 else -2),
             head(pitch=0.1))


_whirl = [(0, L, P(hips(yaw=_Y0))),
          (3, OUT3, P(hips(pitch=-0.15, yaw=_Y0 - 0.95, roll=-0.05), R(pitch=-0.5, yaw=-1.0, roll=0.4),
                      Lf(pitch=-0.4, yaw=0.5, roll=-0.4), legs(0.3, -0.3, 0.12, -0.12), head(pitch=0.05))),
          (5, IN, _spin(5, 0))]
for _i, _t in enumerate(range(7, SPIN_TICKS - 3, 2)):
    _whirl.append((_t, L, _spin(_t, _i // 2 + 1)))
_whirl.append((SPIN_TICKS, OUT, P(hips(pitch=-0.2, yaw=0.55, roll=0.04, plant=1.0), R(pitch=-0.3, yaw=-0.4, roll=0.5),
                                  Lf(pitch=-0.2, roll=-0.9), legs(0.25, -0.25, 0.1, -0.1), head(pitch=0.05))))
_whirl.append((SPIN_TICKS + 4, SINE, P(hips(yaw=-0.1), R(pitch=-0.35, roll=0.2), Lf(roll=-0.3), legs(0.04, -0.04))))
_whirl.append((SPIN_TICKS + 7, SINE, P(hips(yaw=0.0), R(pitch=-0.3, roll=0.1), Lf(roll=-0.15))))
ANIMS["whirlwind"] = Anim("Wind up, spin for 3 seconds stepping into the turn, blade out, overshoot and unwind",
                          _whirl, springs={"head": (4.5, 0.45)}, head_follow=(1.0, 0.4))

# --- Earthshatter: coil, leap far forward, plunge the blade into the ground on one knee, grind it while the
# crack runs (1 block a tick for 12 ticks), then wrench it out
ANIMS["earthshatter"] = Anim("Coil, leap forward, plunge the blade down on one knee, grind it, wrench it out", [
    (0, L, P()),
    (1, OUT, P(hips(pitch=-0.2, yaw=-0.55, roll=0.06), R(pitch=-1.2, yaw=0.7, roll=0.2), Lf(pitch=-1.1, yaw=0.55, dx=-1),
               legs(0.35, -0.3, 0.1, -0.1), head(pitch=0.15))),
    (2, OUT3, P(hips(pitch=0.2, yaw=-0.3, lift=0.26, z=-0.15), R(pitch=-3.35, yaw=0.2, roll=-0.1, dy=-1.5),
                Lf(pitch=-3.25, yaw=0.1, roll=0.12, dy=-1.5), legs(0.6, -0.75, rdy=-3, ldy=-2), head(pitch=-0.35))),
    (4, IN4, P(hips(pitch=-1.1, yaw=0.12, z=-0.42), R(pitch=0.15, roll=-0.08, dz=-1), Lf(pitch=0.2, roll=0.1, dz=-1),
               legs(1.15, -0.95, 0.1, -0.14, rdy=-1, ldz=-2), head(pitch=0.4), shake(1.0))),
    (6, OUT, P(hips(pitch=-0.95, yaw=0.08, z=-0.4), R(pitch=0.0, roll=-0.1), Lf(pitch=0.05, roll=0.12),
               legs(1.1, -0.92, 0.1, -0.14, rdy=-1, ldz=-2), head(pitch=0.25), shake(0.5))),
    # grinding the blade down while the shockwave runs: lean in hard, ease, lean in again
    (9, SINE, P(hips(pitch=-1.14, yaw=0.02, z=-0.45), R(pitch=0.18, roll=-0.1, dy=1), Lf(pitch=0.22, roll=0.12, dy=1),
                legs(1.18, -0.97, 0.1, -0.14, rdy=-1, ldz=-2), head(pitch=0.15), shake(0.5))),
    (12, SINE, P(hips(pitch=-0.98, yaw=0.08, z=-0.41), R(pitch=0.02, roll=-0.1), Lf(pitch=0.06, roll=0.12),
                 legs(1.12, -0.93, 0.1, -0.14, rdy=-1, ldz=-2), head(pitch=0.25), shake(0.3))),
    (15, SINE, P(hips(pitch=-1.1, yaw=0.03, z=-0.44), R(pitch=0.12, roll=-0.1, dy=0.8), Lf(pitch=0.16, roll=0.12, dy=0.8),
                 legs(1.15, -0.95, 0.1, -0.14, rdy=-1, ldz=-2), head(pitch=0.0), shake(0.35))),
    # wrench it out: the shoulders heave up and the blade comes up high
    (17, OUT4, P(hips(pitch=-0.15, z=-0.2), R(pitch=-1.7, roll=-0.05, dy=-1), Lf(pitch=-1.5, roll=0.08, dy=-1),
                 legs(0.35, -0.4, 0.05, -0.06, ldz=-1), head(pitch=-0.15))),
    (19, OUT, P(hips(pitch=0.06, z=-0.12), R(pitch=-1.9, dy=-1.2), Lf(pitch=-1.7, dy=-1.2), legs(0.25, -0.3, 0.04, -0.05),
                head(pitch=-0.2))),
    (24, SINE, P(hips(pitch=-0.02), R(pitch=-0.55), Lf(pitch=-0.35), legs(0.04, -0.04))),
], head_follow=(0.5, 0.45))

SKILLS = ["charge", "cleave", "war_cry", "ground_slam", "rage", "whirlwind", "earthshatter"]
assert sorted(ANIMS) == sorted(SKILLS)

EASINGS = {"LINEAR", "INSINE", "OUTSINE", "INOUTSINE", "INQUAD", "OUTQUAD", "INOUTQUAD", "INCUBIC",
           "OUTCUBIC", "INOUTCUBIC", "INQUART", "OUTQUART", "INOUTQUART", "INEXPO", "OUTEXPO", "INOUTEXPO"}


# --- baking ---------------------------------------------------------------------------------

def channels(anim):
    ch = set()
    for _, _, p in anim.keys:
        for part, ax in p.items():
            ch.update((part, a) for a in ax)
    ch.add(("hips", "plant"))
    return sorted(ch)


# Segments that keep their own easing instead of the spline: impacts that arrive at full speed
# (EASEIN*) and explosive releases (EASEOUTEXPO). Everything else flows through its keys on a
# monotone cubic spline, so motion carries through a pose instead of stopping at every key.
KEEP_EASING = {"EASEINQUAD", "EASEINCUBIC", "EASEINQUART", "EASEOUTEXPO"}
LEAD = {"hips": 0.4}   # the hips move this many ticks ahead of the rest of the body


def _tangents(ts, vs):
    """Fritsch-Carlson slopes: C1-smooth, never overshoots between keys, 0 at the ends."""
    n = len(ts)
    d = [(vs[k + 1] - vs[k]) / (ts[k + 1] - ts[k]) for k in range(n - 1)]
    m = [0.0] * n
    for k in range(1, n - 1):
        if d[k - 1] * d[k] > 0:
            h0, h1 = ts[k] - ts[k - 1], ts[k + 1] - ts[k]
            w1, w2 = 2 * h1 + h0, h1 + 2 * h0
            m[k] = (w1 + w2) / (w1 / d[k - 1] + w2 / d[k])
    return m


def _curves(anim):
    if getattr(anim, "_curves", None) is None:
        ts = [k[0] for k in anim.keys]
        curves = {}
        for part, a in channels(anim):
            dflt = 1.0 if a == "plant" else 0.0
            vs = [k[2].get(part, {}).get(a, dflt) for k in anim.keys]
            curves[(part, a)] = (vs, _tangents(ts, vs))
        anim._curves = (ts, curves)
    return anim._curves


def authored(anim, t):
    """Posed channel values at a fractional tick. A channel a key leaves out is 0 in that key
    (plant: 1), so every key is a whole pose."""
    ts, curves = _curves(anim)
    keys = anim.keys
    out = {}
    for (part, a), (vs, ms) in curves.items():
        tt = min(max(t + LEAD.get(part, 0.0), ts[0]), ts[-1])
        val = vs[-1]
        for i in range(len(ts) - 1):
            if ts[i] <= tt < ts[i + 1]:
                h, u = ts[i + 1] - ts[i], (tt - ts[i]) / (ts[i + 1] - ts[i])
                e = keys[i + 1][1]
                if e in KEEP_EASING:
                    val = vs[i] + (vs[i + 1] - vs[i]) * rig.ease(e, u)
                else:
                    u2, u3 = u * u, u * u * u
                    val = ((2 * u3 - 3 * u2 + 1) * vs[i] + (u3 - 2 * u2 + u) * h * ms[i]
                           + (-2 * u3 + 3 * u2) * vs[i + 1] + (u3 - u2) * h * ms[i + 1])
                break
        out.setdefault(part, {})[a] = val
    return out


def _noise(t, k):
    return math.sin(t * 2.9 + k * 1.7) * 0.6 + math.sin(t * 5.3 + k * 2.3) * 0.4


def bake(anim):
    """One solved pose per tick: {part: {pitch, yaw, roll, x, y, z}}."""
    for _, e, _ in anim.keys:
        assert e.upper().replace("EASE", "", 1) in EASINGS, e
    end = anim.keys[-1][0]
    springs = {}  # (part, axis) -> [value, velocity]
    dt = 1 / 20 / SUB
    poses = []
    for step in range(end * SUB + 1):
        t = step / SUB
        a = authored(anim, t)
        for part, (hz, zeta) in anim.springs.items():
            w = TAU * hz
            for ax in ("pitch", "yaw", "roll"):
                target = a.get(part, {}).get(ax, 0.0)
                s = springs.setdefault((part, ax), [target, 0.0])
                s[1] += (w * w * (target - s[0]) - 2 * zeta * w * s[1]) * dt
                s[0] += s[1] * dt
                a.setdefault(part, {})[ax] = s[0]
        if step % SUB == 0:
            poses.append(solve(anim, a, t))
    return poses


def solve(anim, a, t):
    def g(part, ax):
        return a.get(part, {}).get(ax, 0.0)

    h = {k: g("hips", k) for k in ("pitch", "yaw", "roll", "x", "z", "lift")}
    plant = a["hips"]["plant"]
    sh = g("fx", "shake")
    if sh:
        h["roll"] += 0.035 * sh * _noise(t, 0)
        h["pitch"] += 0.025 * sh * _noise(t, 5)
    body = dict(pitch=h["pitch"], yaw=h["yaw"], roll=h["roll"], x=h["x"], y=0.0, z=h["z"])
    bmT = rig.tr(rig.body_in_model(body))
    out = {}
    for side in ("rightArm", "leftArm"):
        d = rig.DEFAULT_POS[side]
        out[side] = dict(pitch=g(side, "pitch"), yaw=g(side, "yaw"), roll=g(side, "roll"),
                         x=d[0] + g(side, "dx"), y=d[1] + g(side, "dy"), z=d[2] + g(side, "dz"))
    for side in ("rightLeg", "leftLeg"):
        d = rig.DEFAULT_POS[side]
        # the leg's pose in the ground's frame: facing forward when planted, turning with the hips when not
        world = rig.mm(rig.ry(-h["yaw"] * (1 - plant)), rig.rot(g(side, "pitch"), g(side, "yaw"), g(side, "roll")))
        p, y, r = rig.euler(rig.mm(bmT, world))
        out[side] = dict(pitch=p, yaw=y, roll=r, x=d[0], y=d[1] + g(side, "dy"), z=d[2] + g(side, "dz"))
    fy, fp = anim.head_follow
    hw = rig.mm(rig.mm(rig.ry(-h["yaw"] * fy), rig.rx(-h["pitch"] * fp)),
                rig.rot(g("head", "pitch"), g("head", "yaw"), g("head", "roll")))
    p, y, r = rig.euler(rig.mm(bmT, hw))
    out["head"] = dict(pitch=p, yaw=y, roll=r, x=0.0, y=0.0, z=0.0)
    if sh:
        for i, part in enumerate(anim.shake_parts or ("head", "rightArm", "leftArm")):
            out[part]["pitch"] += 0.07 * sh * _noise(t, 11 + i)
            out[part]["roll"] += 0.05 * sh * _noise(t, 17 + i)
            if part == "head":
                out[part]["yaw"] += 0.08 * sh * _noise(t, 23)
    body["y"] = h["lift"] - rig.foot_low(out, body)
    out["body"] = body
    if "sword" in a:
        sp, sy, sr = g("sword", "pitch"), g("sword", "yaw"), g("sword", "roll")
        ip, iy, ir = rig.item_turn(sp, sy, sr)
        out["rightItem"] = dict(pitch=ip, yaw=iy, roll=ir, x=0.0, y=0.0, z=0.0)
    return out


def unwrap(values):
    out = [values[0]]
    for v in values[1:]:
        v += TAU * round((out[-1] - v) / TAU)
        out.append(v)
    return out


def to_json(skill):
    anim = ANIMS[skill]
    return serialize('warrior_' + skill, anim, bake(anim))


def serialize(skill, anim, poses):
    end = len(poses) - 1
    series = {}
    parts = [part for part in rig.PARTS if part in poses[0]]
    for part in parts:
        for ax in rig.AXES:
            vals = [p[part][ax] for p in poses]
            if ax in ("pitch", "yaw", "roll") and not (part == "body" and ax == "yaw"):
                vals = unwrap(vals)
            series[(part, ax)] = vals
    # the Whirlwind spin must end on 0 turns, or the blend back to vanilla would unwind it
    assert abs(series[("body", "yaw")][-1]) < 0.2, skill
    moves = []
    for t in range(end + 1):
        for part in parts:
            moves.append({"tick": t, "easing": L, "turn": 0,
                          part: {ax: round(series[(part, ax)][t], 4) for ax in rig.AXES}})
    return {
        "name": skill,
        "author": "Kingdom Core",
        "description": anim.desc,
        "emote": {
            "isLoop": "false", "returnTick": 0, "beginTick": 0, "endTick": end, "stopTick": end + RETURN,
            "degrees": False, "easeBeforeKeyframe": True, "moves": moves,
        },
    }


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    out = os.path.join(os.path.abspath(root), "src", "main", "resources", "assets", "kingdom_core", "player_animations")
    if os.name == "nt":
        out = "\\\\?\\" + out  # long Windows paths
    os.makedirs(out, exist_ok=True)
    for skill in SKILLS:
        path = os.path.join(out, "warrior_" + skill + ".json")
        with open(path, "w", newline="\n") as f:
            json.dump(to_json(skill), f, separators=(",", ":"))
            f.write("\n")
        print("wrote", os.path.basename(path), os.path.getsize(path) // 1024, "KB")


if __name__ == "__main__":
    main()
