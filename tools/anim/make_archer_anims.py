"""Bake the Archer release phrases in Minecraft rig space. Run from the mod root."""
import json
from math import sin, cos, pi
from pathlib import Path

import rig

# tick, bow elevation, bow cant, draw-arm sweep, spine turn, lean, stride,
# crouch, guide elbow lift, grip follow-through. Radians except crouch (blocks).
# Successful skills already fire at tick zero. The first key IS the release.
rest = (0, .32, .19, 0, 0, 0, .045, 0, .15, .32)


def end(t):
    return (t, *rest[1:])


phrases = {
    "triple_shot": [
        (0, 1.55, -.59, .62, .24, -.06, .24, .06, 1.52, -.02),
        (2, 1.64, -.68, -.22, .11, .04, .27, .065, 1.54, .13),
        (6, 1.42, -.31, -.77, -.19, .09, .24, .045, 1.14, -.16),
        (10, .99, .15, -.44, -.14, .01, .19, .03, .53, -.26), end(18)],
    "roll": [
        (0, .59, .31, .1, 0, -.08, .12, .04, .34, .19),
        (3, .89, .64, .72, -.24, -.43, .41, .19, 1.2, .08),
        (6, 1.14, .85, 1.06, -.49, -.66, .68, .29, 1.42, .29),
        (9, 1.02, .44, .22, -.21, -.46, .52, .19, .79, .14),
        (12, .68, .21, -.32, .13, -.23, .33, .14, .45, -.04), end(19)],
    "snare_arrow": [
        (0, 1.56, .39, .65, .18, -.08, .23, .06, 1.56, -.08),
        (2, 1.52, .53, .14, .11, -.09, .26, .07, 1.64, .06),
        (6, 1.02, .77, -.31, .29, -.23, .34, .115, .89, -.27),
        (9, .76, .49, .44, .34, -.18, .32, .09, .65, -.44),
        (13, .81, .18, .56, .18, -.07, .19, .04, .96, -.2), end(20)],
    "explosive_arrow": [
        (0, 1.51, .12, .61, .19, -.14, .32, .12, 1.52, -.04),
        (2, 1.87, .26, -.21, -.06, .12, .36, .085, 1.83, .28),
        (5, 1.94, .37, -.83, -.21, .2, .39, .075, 1.39, -.07),
        (10, 1.22, .51, -.62, -.09, -.11, .32, .12, .51, -.32),
        (15, .79, .18, .15, .08, -.07, .19, .055, .73, -.08), end(23)],
    "arrow_rain": [
        (0, 1.88, -.45, .59, .27, -.14, .21, .1, 1.38, -.04),
        (4, 2.14, -.21, .46, .21, .05, .28, .06, 1.75, .18),
        (8, 2.66, .13, -.21, -.09, .15, .18, .022, 1.94, .09),
        (11, 2.72, .28, -.78, -.24, .19, .16, .018, 1.52, -.21),
        (16, 2.53, .48, -.91, -.31, .11, .22, .042, .93, -.28),
        (23, 1.18, .29, -.36, -.1, -.09, .24, .055, .61, -.17), end(32)],
    "piercing_shot": [
        (0, 1.58, -.02, .55, .21, -.08, .21, .06, 1.59, 0),
        (2, 1.61, -.03, .03, .16, -.04, .23, .045, 1.61, .09),
        (5, 1.57, -.08, -.55, .08, -.03, .225, .04, 1.57, -.08),
        (10, 1.55, -.07, -.62, .05, -.035, .21, .043, 1.46, -.06),
        (15, 1.17, .12, -.18, .1, -.02, .16, .02, .68, -.22), end(22)],
}

# Ten indexed beats, no accumulated phase drift. The bow stays on line while the
# opposite shoulder cycles. A larger tenth impulse carries through to recovery.
volley = []
for i in range(10):
    side = (-1) ** i
    power = i / 9
    volley.append((2*i, 1.56, .09*side, .49, .14+.04*side, -.08-.06*power,
                   .2+.1*power, .055+.045*power, 1.5, -.04))
    if i < 9:
        volley.append((2*i+1, 1.64, .12*side, .19-.11*power, .075+.035*side,
                       -.035-.055*power, .21+.1*power, .055+.045*power, 1.63, .075))
phrases["barrage"] = volley + [
    (20, 1.89, -.26, -.38, -.11, .12, .34, .07, 1.71, .19),
    (23, 1.72, -.46, -.91, -.29, .14, .33, .08, 1.18, -.14),
    (28, .87, .04, -.49, -.16, -.08, .25, .08, .44, -.29), end(36)]


def sample(keys, tick):
    """Monotone cubic interpolation with zero velocity at extrema."""
    i = next(i for i in range(len(keys)-1) if tick <= keys[i+1][0])
    a, b = keys[i:i+2]
    dt = b[0]-a[0]
    u = (tick-a[0])/dt

    def slope(k, j):
        if k == 0 or k == len(keys)-1:
            return 0
        x, y, z = keys[k-1:k+2]
        m = (y[j]-x[j])/(y[0]-x[0])
        n = (z[j]-y[j])/(z[0]-y[0])
        return 0 if m*n <= 0 else 2*m*n/(m+n)

    return [a[j]+(b[j]-a[j])*u*u*(3-2*u)+dt*u*(1-u)*(
        (1-u)*slope(i, j)-u*slope(i+1, j)) for j in range(1, len(a))]


def pose(skill, t):
    keys = phrases[skill]
    lift, cant, sweep, turn, lean, stride, dip, elbow, grip = sample(keys, t)
    look = sample(keys, max(0, t-1))[4]
    aim = min(1, max(0, (lift-.32)/1.15))
    # The rigid leg's vertical reach shortens as the stance widens.
    drop = .7*(1-cos(stride))
    tilt = -.24*cant
    hand = max(0, 1-abs(sweep-.36)*1.4) * aim
    parts = {
        "body": (lean, -turn, tilt*.26, -.06*sin(turn), -max(dip, drop), -.17*sin(lean)),
        "head": (-look*.62 - max(0, lift-1.73)*.58, -turn, -tilt*.34),
        "rightArm": (-lift, .19-.29*aim-turn, cant*.35 + .33*max(0, lift-1.86)),
        "leftArm": (-elbow, sweep-turn, -.16+tilt, 5, 2, hand*3.6),
        "rightItem": rig.item_turn(-grip + .66*max(0, lift-1.85), 0, cant*.82),
        "leftLeg": (stride-lean, -.18-turn, -.115),
        "rightLeg": (-stride-lean, .15-turn, .115),
    }
    if skill == "arrow_rain":
        # The helmet extends past the cheek. Open the shoulder laterally as the bow rises.
        sky = max(0, lift-1.78)
        parts["rightArm"] = (-lift, .16-turn, cant*.25 + .52*sky, -5-.95*sky, 2-.68*sky, 0)
        parts["rightItem"] = rig.item_turn(-grip + .35*sky, .2*sky, -.55*sky)
    if skill == "roll":
        tuck = sin(pi*min(t/13, 1))**2
        parts["head"] = (.43*tuck, -.6*turn, -.19*tuck)
        parts["body"] = (lean, turn, -.45*tuck, -.14*tuck, -dip, 0)
    # The rigid shins cannot bend. Solve root height against all eight sole
    # corners and retain the authored sink as extra leg separation instead.
    for leg, direction in (("leftLeg", 1), ("rightLeg", -1)):
        pitch, yaw, roll = parts[leg]
        parts[leg] = (pitch + direction*dip*.85, yaw, roll)
    body = dict(zip(rig.AXES, parts["body"]))
    state = {leg: dict(zip(rig.AXES, parts[leg] + rig.DEFAULT_POS[leg]))
             for leg in ("leftLeg", "rightLeg")}
    body["y"] -= rig.foot_low(state, body)
    parts["body"] = tuple(body[axis] for axis in rig.AXES)
    return parts


def build(skill):
    end_tick = phrases[skill][-1][0]
    moves = []
    for t in range(end_tick+1):
        for bone, values in pose(skill, t).items():
            moves.append({"tick": t, "easing": "LINEAR", "turn": 0,
                          bone: dict(zip(rig.AXES, map(lambda x: round(x, 5), values)))})
    return dict(name="archer_"+skill, author="Kingdom Core", emote=dict(
        isLoop="false", returnTick=0, beginTick=0, endTick=end_tick, stopTick=end_tick+5,
        degrees=False, easeBeforeKeyframe=True, moves=moves))


if __name__ == "__main__":
    out = Path("src/main/resources/assets/kingdom_core/player_animations")
    for skill in phrases:
        clip = build(skill)
        (out/(clip["name"]+".json")).write_text(json.dumps(clip, separators=(",", ":"))+"\n",
                                                encoding="utf8", newline="\n")
