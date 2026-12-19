"""Regression checks for the baked resources and handoff to vanilla."""
import json
import math
from pathlib import Path
import unittest

import make_mage_anims as mage
import make_warrior_anims as warrior
import rig

RES = Path(__file__).resolve().parents[2] / "src/main/resources"
FILES = RES / "assets/kingdom_core/player_animations"


class MageAnimations(unittest.TestCase):
    def test_coverage(self):
        data = json.loads((RES / "data/kingdom_core/kingdom_classes/mage.json").read_text(encoding="utf8"))
        self.assertEqual(set(mage.CASTS), {s["id"] for s in data["skills"] if s["type"] == "active"})

    def test_export(self):
        for name in (*mage.CASTS, "staff_bolt"):
            with self.subTest(skill=name):
                clip = mage.build(name)
                self.assertEqual(clip, json.loads((FILES / f"mage_{name}.json").read_text()))
                em = clip["emote"]
                tracks = rig.tracks_of(em)
                for tick in range(em["endTick"] + 1):
                    pose = rig.sample_emote(em, tick, tracks)
                    self.assertGreaterEqual(rig.foot_low(pose, pose["body"]), -.001)
                    for axis in "xyz":
                        self.assertEqual(pose["rightItem"][axis], 0)
                    for part in pose.values():
                        self.assertTrue(all(math.isfinite(v) for v in part.values()))
                self.assertEqual(rig.sample_emote(em, em["stopTick"], tracks),
                                 {p: {a: rig.default(p, a) for a in rig.AXES} for p in rig.PARTS})

    def test_no_single_tick_snaps(self):
        # Compare orientations, so equivalent Euler angles at the wrap point still pass.
        for skill in (*mage.CASTS, "staff_bolt"):
            clip = mage.build(skill)["emote"]
            tracks = rig.tracks_of(clip)
            previous = {}
            for tick in range(clip["stopTick"] + 1):
                for part, pose in rig.sample_emote(clip, tick, tracks).items():
                    rotation = rig.rot(pose["pitch"], pose["yaw"], pose["roll"])
                    if part in previous:
                        delta = rig.mm(rig.tr(previous[part]), rotation)
                        cosine = (sum(delta[i][i] for i in range(3)) - 1) / 2
                        self.assertGreater(cosine, math.cos(math.radians(40)), (skill, part, tick))
                    previous[part] = rotation

    def test_contacts_and_grip_clearance(self):
        for skill, (side, _, _, land, push) in mage.STEPS.items():
            em = mage.build(skill)["emote"]
            tracks = rig.tracks_of(em)
            support = "rightLeg" if side == 1 else "leftLeg"
            pivot = None
            for tick in range(em["endTick"] + 1):
                pose = rig.sample_emote(em, tick, tracks)
                body = pose["body"]
                leg = pose[support]
                rot = rig.rot(leg["pitch"], leg["yaw"], leg["roll"])
                foot = rig.to_render([leg[k] + v for k, v in zip("xyz", rig.mv(rot, [0, 12, 0]))], body)
                if pivot is None:
                    pivot = foot
                self.assertLess(math.hypot(foot[0] - pivot[0], foot[2] - pivot[2]), .001, (skill, tick))
                if land <= tick <= push:
                    soles = [rig.foot_low({"rightLeg": pose[k], "leftLeg": pose[k]}, body)
                             for k in ("rightLeg", "leftLeg")]
                    self.assertAlmostEqual(*soles, delta=.001, msg=(skill, tick))
                # Probe the held shaft in sixteenths in the head's local space.
                arm, head = pose["rightArm"], pose["head"]
                inverse = rig.tr(rig.rot(head["pitch"], head["yaw"], head["roll"]))
                arm_rot = rig.rot(arm["pitch"], arm["yaw"], arm["roll"])
                for i in range(-6, 10):
                    tip = rig.mv(rig.rx(-pose["rightItem"]["pitch"]), [0, .04 * i, -i])
                    offset = rig.mv(arm_rot, [a + b for a, b in zip(rig.HAND, tip)])
                    p = [arm[k] + v for k, v in zip("xyz", offset)]
                    x, y, z = rig.mv(inverse, p)
                    self.assertGreater(max(abs(x), abs(y + 4), abs(z)), 4.35, (skill, tick))

    def test_warrior_export(self):
        for name in warrior.SKILLS:
            self.assertEqual(warrior.to_json(name), json.loads((FILES / f"warrior_{name}.json").read_text()))


if __name__ == "__main__":
    unittest.main()
