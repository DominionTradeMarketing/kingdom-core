"""Bake the seven Mage casts with the shared player rig. Run from the repo root."""
import json
import math
from pathlib import Path
import sys

import rig
from make_warrior_anims import Anim, P, R, Lf, L, hips, head, legs, bake, authored, serialize


def key(t, body, staff, palm, *, gaze=0, lift=0, wrist=0):
    """Torso, arms and wrist in radians. The root and legs are solved after baking."""
    return t, L, P(hips(*body, lift=lift), R(*staff), Lf(*palm), head(gaze),
                   legs(),
                   {"grip": {"pitch": wrist}})


def rest(t):
    return key(t, (0, 0), (-.12, 0, .06), (-.04, 0, -.06))


# Each phrase starts in locomotion. Shoulders, spine, grip and free hand arrive on
# different beats. Hits are immediate in gameplay; these are short caster reactions.
CASTS = {
    "fireball": Anim("Load over the back hip, drive the staff out and let the tip whip high.", [
        rest(0),
        key(2, (.09, -.43, .12), (-.94, .76, .44), (-1.04, .35, -.36), wrist=-.27),
        key(4, (-.2, .22, .03), (-1.68, .47, .04), (-.85, -.31, -.94), wrist=.86),
        key(5, (-.36, .62, -.12), (-1.88, .51, -.03, 0, 0, -1), (-.24, -.5, -1.03), wrist=1.31),
        key(7, (-.19, .74, -.18), (-2.02, .44, -.08), (.44, -.23, -.72), wrist=1.05),
        key(10, (.08, .48, -.1), (-1.57, .55, .17), (.32, .14, -.36), wrist=.18),
        key(15, (-.02, -.12), (-.57, .55, .27), (-.33, .16, -.13), wrist=-.32),
        rest(20),
    ]),
    "frost_nova": Anim("Hook the staff inward, stamp and carve a low crescent across the ice.", [
        rest(0),
        key(3, (.12, -.41, .14), (-1.46, .14, .39), (-1.2, .44, -.14), gaze=-.11),
        key(5, (.06, -.54, .24), (-2.04, .45, .23), (-1.51, .52, -.19), gaze=.28, wrist=.44),
        key(8, (-.59, .28, .15), (-.94, .26, .51), (-.82, -.65, -1.24), gaze=.3, wrist=1.04),
        key(10, (-.48, .64, -.09), (-.56, -.28, .99), (.11, -.51, -1.34), gaze=.25, wrist=.79),
        key(14, (-.17, .46, -.16), (-.71, -.17, 1.22), (-.07, -.44, -.84), wrist=.1),
        key(18, (.04, .03, -.08), (-.47, .42, .52), (-.3, 0, -.45), wrist=-.25),
        rest(24),
    ]),
    "blink": Anim("Slip out of the fold shoulder first and skate into a low catch.", [
        rest(0),
        key(2, (-.38, .29, -.21), (.54, .2, .33), (-.86, .17, -.14), lift=.12),
        key(4, (-.72, .48, -.31), (1.1, .1, .46), (-1.62, .28, -.1), lift=.06, wrist=.38),
        key(6, (-.51, -.13, -.14), (.79, .4, .81), (-1.1, -.52, -.58), gaze=.16),
        key(9, (-.1, -.41, .1), (-.21, .69, .44), (-.23, -.33, -.72), wrist=-.45),
        key(12, (.05, -.09), (-.48, .19, .11), (.12, .1, -.23)),
        rest(16),
    ]),
    "chain_lightning": Anim("Drag charge from the high staff to a spearing left palm.", [
        rest(0),
        key(3, (.17, .32, -.18), (-1.54, .62, .17), (-1.29, .48, -.12), wrist=.26),
        key(5, (-.13, -.46, -.09), (-2.14, .63, -.43), (-1.72, -.62, -.14, 0, 0, -1), wrist=.79),
        key(7, (-.29, -.8, .09), (-1.91, .93, -.63), (-1.92, -.63, .07), wrist=.56),
        key(9, (.02, -.57, .17), (-1.42, .96, -.18), (-1.31, -.24, -.17), wrist=.14),
        key(11, (-.21, -.76, .08), (-1.17, .76, .36), (-1.83, -.48, 0, 0, 0, -1)),
        key(15, (-.09, -.4), (-.59, .63, .48), (-1.19, -.61, -.24), wrist=-.24),
        rest(22),
    ], springs={"head": (4, .65)}),
    "meteor": Anim("Scoop a solar disc skyward, suspend and wrench it down on tick thirty.", [
        rest(0),
        key(5, (-.32, -.56, .2), (-.45, .62, .62), (-1.17, .39, -.18), gaze=.29, wrist=.45),
        key(10, (.04, -.77, .17), (-1.39, .92, .24), (-1.67, -.08, -.41), gaze=-.17),
        key(15, (.24, -.35, -.11), (-2.57, .43, -.36), (-1.16, -.61, -1.1), gaze=-.64, wrist=1.01, lift=.17),
        key(20, (.32, .12, -.19), (-2.94, .13, -.23), (-1.87, -.56, .14), gaze=-.74, wrist=1.34, lift=.32),
        key(24, (.31, -.22, -.08), (-2.99, .04, -.27), (-2.28, -.38, .43), gaze=-.45, wrist=1.26, lift=.35),
        key(27, (.07, -.45, .18), (-2.79, .37, -.39), (-1.17, -.43, -.23), gaze=.04, wrist=1.06, lift=.24),
        key(30, (-.67, .52, .08), (-1.26, .36, .06), (.32, -.21, -.94), gaze=.44, wrist=1.25),
        key(32, (-.72, .76, -.04), (-1.01, .09, .31), (.67, -.17, -.71), gaze=.4, wrist=1.09),
        key(36, (-.39, .45, -.1), (-1.12, .34, .36), (.29, -.28, -.61), gaze=.12, wrist=.45),
        key(41, (-.04, .21), (-.82, .42, .14), (-.22, .09, -.23), wrist=-.19),
        rest(47),
    ]),
    "arcane_barrier": Anim("Trace the keystone, split the seal open and brace with the free hand.", [
        rest(0),
        key(3, (.18, .45, .12), (-1.37, -.23, .04), (-1.16, .42, -.11), gaze=.23),
        key(6, (-.03, .13, -.17), (-2.09, .21, -.24), (-1.29, -.12, -.42), wrist=.38),
        key(9, (-.19, -.57, -.12), (-1.24, .74, .39), (-1.72, -.37, 0, 0, 0, -1), wrist=-.14),
        key(12, (.15, -.72, .12), (-.59, .47, .38), (-1.43, -.43, -.23), gaze=.16, wrist=-.61),
        key(16, (-.08, -.55, .1), (-.93, .29, .2), (-1.69, -.39, .08), wrist=-.43),
        key(20, (-.06, -.24), (-1.01, -.07, .13), (-1.04, -.46, -.24), wrist=-.26),
        rest(26),
    ]),
    "blizzard": Anim("Scoop a crosswind, carry it overhead and unspool it downrange.", [
        rest(0),
        key(4, (-.25, -.58, .23), (-.65, .35, .85), (-1.39, .44, -.11), gaze=.2, wrist=.43),
        key(9, (.03, -.94, .13), (-1.45, 1.02, .41), (-.87, .13, -.83), gaze=-.22, wrist=.18),
        key(14, (.25, -.42, -.28), (-2.53, .43, -.66), (-.32, -.63, -1.28), gaze=-.52, wrist=1.16, lift=.13),
        key(18, (.15, .37, -.31), (-2.78, -.22, -.39), (-.81, -.66, -1.03), gaze=-.32, wrist=1.31, lift=.22),
        key(22, (-.23, .94, -.13), (-1.93, -.24, .13), (.19, -.36, -.87), wrist=1.08, lift=.08),
        key(25, (-.28, .68, .11), (-1.48, .41, .4), (.45, -.38, -.47), wrist=.66),
        key(30, (.05, .04, .09), (-1.03, .73, .27), (-.16, -.16, -.4), wrist=-.13),
        rest(36),
    ]),
}


# Stepping foot, lateral and forward reach in blocks, plant and return ticks.
STEPS = {
    "fireball": (1, .18, .46, 5, 11),
    "frost_nova": (-1, .41, .27, 8, 14),
    "blink": (1, .19, .59, 5, 8),
    "chain_lightning": (-1, .23, .4, 5, 13),
    "meteor": (1, .28, .38, 6, 35),
    "arcane_barrier": (-1, .22, .37, 7, 18),
    "blizzard": (1, .32, .32, 7, 25),
}


def plant_feet(skill, poses):
    """Keep the support foot planted while the hips travel over the advancing foot.
    Solve each rigid leg in world space, then undo the pelvis rotation for Player Animator.
    """
    side, width, reach, land, push = STEPS[skill]
    length = 12 * rig.MODEL_SCALE / 16
    for t, pose in enumerate(poses):
        b = pose["body"]
        lift = rig.foot_low(pose, b)
        f = min(1, t / land, (len(poses) - 1 - t) / (len(poses) - 1 - push))
        stride = f * f * (3 - 2 * f)
        weight = .44 - .23 * b["pitch"]
        b["x"] = -side * width * stride * weight
        b["z"] = -reach * stride * weight
        inv = rig.tr(rig.body_in_model(b))
        for name, sign in (("rightLeg", -1), ("leftLeg", 1)):
            stepping = sign == side
            leg = pose[name]
            leg["y"] = 12
            hip = rig.to_render([leg[k] for k in "xyz"], b)
            x = sign * (1.9 * rig.MODEL_SCALE / 16 + (width * stride if stepping else 0))
            z = .1 * rig.MODEL_SCALE / 16 - (reach * stride if stepping else 0)
            pitch = math.asin((z - hip[2]) / length)
            roll = math.asin(-(x + hip[0]) / (length * math.cos(pitch)))
            world = rig.rot(pitch, 0, roll)
            angles = rig.euler(rig.mm(inv, world))
            leg.update(zip(("pitch", "yaw", "roll"), angles))

        # Rigid cuboids have no knees. Centre the pelvis between both contact
        # solutions and distribute the remaining sub-pixel error at each hip.
        legs_at = [pose["rightLeg"], pose["leftLeg"]]
        soles = [rig.foot_low({"rightLeg": leg, "leftLeg": leg}, b) for leg in legs_at]
        centre = sum(soles) / 2
        b["y"] += lift - centre
        for leg, sole, sign in zip(legs_at, soles, (-1, 1)):
            toe = .095 * math.sin(math.pi * stride) if sign == side else 0
            offset = rig.mv(inv, [0, (sole - centre - toe) * 16 / rig.MODEL_SCALE, 0])
            for axis, delta in zip("xyz", offset):
                leg[axis] += delta



def soften(poses):
    """Round hard reversals on a three-tick window without shifting impact beats.
    Preserve authored lift and solve the soles again after filtering rotations.
    """
    for i, pose in enumerate(poses):
        if i == 0 or i == len(poses) - 1:
            yield pose
            continue
        filtered = {}
        for part, axes in pose.items():
            filtered[part] = {axis: .25 * poses[i - 1][part][axis] + .5 * value
                              + .25 * poses[i + 1][part][axis] for axis, value in axes.items()}
        lift = rig.foot_low(pose, pose["body"])
        filtered["body"]["y"] += lift - rig.foot_low(filtered, filtered["body"])
        yield filtered



# Basic wand attack uses the same sixteen-tick cadence as GearWeapons.Staff.
BOLT = Anim("Roll the wrist, point, let the wrist absorb the kick.", [
    rest(0),
    key(2, (.03, -.16), (-.72, .38, .23), (-.24, .09, -.12), wrist=-.15),
    key(4, (-.1, .24), (-1.58, .21, .13), (.09, .08, -.27), wrist=1.15),
    key(6, (.03, .11), (-1.59, .22, .14), (.06, .05, -.19), wrist=.59),
    rest(10),
])


def build(skill):
    anim = BOLT if skill == "staff_bolt" else CASTS[skill]
    poses = bake(anim)
    for tick, pose in enumerate(poses):
        # Item X is reversed in the hand. Rotate at the grip without translating it.
        pose["rightItem"] = dict(pitch=-authored(anim, tick)["grip"]["pitch"],
                                 yaw=0, roll=0, x=0, y=0, z=0)
    poses = list(soften(poses))
    if anim is not BOLT:
        plant_feet(skill, poses)
    return serialize("mage_" + skill, anim, poses)


if __name__ == "__main__":
    out = Path(sys.argv[1] if len(sys.argv) > 1 else ".") / "src/main/resources/assets/kingdom_core/player_animations"
    out.mkdir(parents=True, exist_ok=True)
    for skill in (*CASTS, "staff_bolt"):
        data = build(skill)
        (out / (data["name"] + ".json")).write_text(
            json.dumps(data, separators=(",", ":"), allow_nan=False) + "\n", encoding="utf8", newline="\n")
