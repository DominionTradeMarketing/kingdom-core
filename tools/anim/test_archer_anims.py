"""Run from the repository root with python -B tools/anim/test_archer_anims.py."""
import json
import math
from pathlib import Path
import unittest

import make_archer_anims as archer
import rig


class ArcherTest(unittest.TestCase):
    def test_registry_matches_resources(self):
        data = json.loads(Path("src/main/resources/data/kingdom_core/kingdom_classes/archer.json").read_text())
        skills = {s["id"] for s in data["skills"] if s["type"] == "active"}
        self.assertEqual(skills, set(archer.phrases))
        for skill in skills:
            clip = archer.build(skill)
            path = Path("src/main/resources/assets/kingdom_core/player_animations") / (clip["name"]+".json")
            self.assertEqual(clip, json.loads(path.read_text()))

    def test_volley(self):
        keys = archer.phrases["barrage"]
        self.assertEqual([t for t, *rest in keys if t <= 18 and rest[2] > .4], list(range(0, 20, 2)))
        self.assertGreater(keys[19][1], keys[17][1])

    def test_transitions(self):
        for skill in archer.phrases:
            emote = archer.build(skill)["emote"]
            tracks = rig.tracks_of(emote)
            previous = None
            for t in range(2*emote["stopTick"]+1):
                frame = rig.sample_emote(emote, t/2, tracks)
                for part, axes in frame.items():
                    self.assertTrue(all(map(math.isfinite, axes.values())))
                    for axis in ("pitch", "yaw", "roll"):
                        if previous:
                            self.assertLess(abs(axes[axis]-previous[part][axis]), .38, (skill, t, part, axis))
                        if t == 2*emote["stopTick"]:
                            self.assertAlmostEqual(axes[axis], 0)
                if t <= 2*emote["endTick"]:
                    self.assertLess(abs(rig.foot_low(frame, frame["body"])), .014, (skill, t))
                previous = frame


if __name__ == "__main__":
    unittest.main()
