"""默认离线测试。设置 PUSHT_SOURCE 后再验证固定修订。"""

import json
import math
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import pyarrow.parquet as pq

from generate import DATA, EPISODES, INFO, LOCK, PREFIX, VIDEO, digests, generate


class SamplesTest(unittest.TestCase):
    def test_samples(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.check_samples(root / "small", None)
            if os.getenv("PUSHT_SOURCE"):
                self.check_samples(root / "real", Path(os.environ["PUSHT_SOURCE"]))

    def check_samples(self, root, source):
        generate(root, source)
        expected = json.loads((root / "expected.json").read_text())
        clean = root / "clean"
        before = digests(clean)
        self.assertEqual(expected["sha256"], before)
        if source:
            self.assertEqual(before, LOCK["sha256"])
            self.assertEqual(expected["controls"], LOCK["controls"])
        else:
            self.assertEqual(expected["controls"], [
                {"episode": 0, "rows": [0, 5], "videoUs": [0, 500000]},
                {"episode": 1, "rows": [5, 10], "videoUs": [500000, 1000000]},
            ])
        data = pq.read_table(clean / DATA)
        episodes = pq.read_table(clean / EPISODES).to_pylist()
        probe = subprocess.check_output([
            "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
            "stream=nb_frames,r_frame_rate,width,height", "-of", "json", str(clean / VIDEO)])
        video = json.loads(probe)["streams"][0]
        self.assertEqual((int(video["nb_frames"]), video["r_frame_rate"], video["width"], video["height"]),
                         (len(data), "10/1", 96, 96))
        self.assertEqual(episodes[0][PREFIX + "to_timestamp"], episodes[1][PREFIX + "from_timestamp"])
        for ep in episodes[:2]:
            self.assertEqual((ep[PREFIX + "chunk_index"], ep[PREFIX + "file_index"]), (0, 0))

        cases = expected["cases"]
        self.assertEqual(set(cases), {"gap", "duplicate-time", "nan-action", "missing-media"})
        for name, changes in [("gap", {DATA, INFO, EPISODES}), ("duplicate-time", {DATA}),
                              ("nan-action", {DATA}), ("missing-media", {VIDEO})]:
            after = digests(root / name)
            self.assertEqual({f for f in before.keys() | after.keys() if before.get(f) != after.get(f)}, changes)
            self.assertTrue(cases[name]["hits"])
        self.assertFalse((root / "missing-media" / VIDEO).exists())

        gap = root / "gap"
        shorter = pq.read_table(gap / DATA)
        self.assertEqual(json.loads((gap / INFO).read_text())["total_frames"], len(data) - 1)
        self.assertEqual(shorter["index"].to_pylist(), list(range(len(data) - 1)))
        self.assertEqual(shorter["frame_index"].slice(0, 4).to_pylist(), [0, 1, 3, 4])
        self.assertTrue(shorter.drop(["index"]).equals(data.take([0, 1, *range(3, len(data))]).drop(["index"])))
        start = 0
        for ep in pq.read_table(gap / EPISODES).to_pylist():
            end = start + ep["length"]
            self.assertEqual((ep["dataset_from_index"], ep["dataset_to_index"]), (start, end))
            self.assertEqual(set(shorter["episode_index"].slice(start, end - start).to_pylist()),
                             {ep["episode_index"]})
            start = end
        self.assertEqual(start, len(shorter))

        duplicate = pq.read_table(root / "duplicate-time" / DATA)
        self.assertTrue(data.drop(["timestamp"]).equals(duplicate.drop(["timestamp"])))
        stamps = data["timestamp"].to_pylist()
        stamps[2] = stamps[1]
        self.assertEqual(duplicate["timestamp"].to_pylist(), stamps)

        nan = pq.read_table(root / "nan-action" / DATA)
        self.assertTrue(data.drop(["action"]).equals(nan.drop(["action"])))
        row = cases["nan-action"]["row"]
        self.assertEqual((nan["episode_index"][row].as_py(), nan["frame_index"][row].as_py()), (1, 2))
        actions = nan["action"].to_pylist()
        self.assertTrue(math.isnan(actions[row][1]))
        actions[row][1] = data["action"][row].as_py()[1]
        self.assertEqual(actions, data["action"].to_pylist())

        with self.assertRaises(FileExistsError):
            generate(root)
        with self.assertRaises(ValueError):
            generate(clean / "nested", clean)
        self.assertEqual(before, digests(clean))
