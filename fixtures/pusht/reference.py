"""独立读取固定修订，输出可与 Connect 比较的统计和首末画面证据。"""

import argparse
import hashlib
import json
import subprocess
from collections import Counter
from pathlib import Path

import pyarrow.parquet as pq

from generate import DATA, EPISODES, INFO, LOCK, PREFIX, VIDEO


def reference(root):
    for name, digest in LOCK["sha256"].items():
        if hashlib.sha256((root / name).read_bytes()).hexdigest() != digest:
            raise ValueError(f"文件与固定修订不符 {name}")
    info = json.loads((root / INFO).read_text())
    episodes = pq.read_table(root / EPISODES).to_pylist()
    data = pq.read_table(root / DATA, columns=["episode_index", "frame_index", "timestamp"])
    ids = data["episode_index"].to_pylist()
    counts = Counter(ids)
    if len(episodes) != len(counts) or len(counts) != info["total_episodes"] or len(data) != info["total_frames"]:
        raise ValueError(f"{DATA} 全量统计不一致")
    offset = 0
    lengths = []
    for number, ep in enumerate(episodes):
        end = offset + counts[number]
        if (ep["episode_index"] != number or ep["length"] != counts[number]
                or (ep["dataset_from_index"], ep["dataset_to_index"]) != (offset, end)
                or set(ids[offset:end]) != {number}):
            raise ValueError(f"{DATA} 轨迹 {number} 边界或行数不一致")
        lengths.append(counts[number])
        offset = end

    # 用真实解码帧的显示时间核对，不用 fps 推算视频时间。
    duration = episodes[1][PREFIX + "to_timestamp"] + 1
    raw = subprocess.check_output([
        "ffprobe", "-v", "error", "-select_streams", "v:0", "-read_intervals", f"%+{duration}",
        "-show_frames", "-show_entries", "frame=best_effort_timestamp_time", "-of", "json", str(root / VIDEO)])
    pts = [round(float(frame["best_effort_timestamp_time"]) * 1_000_000) for frame in json.loads(raw)["frames"]]
    edges = []
    for control in LOCK["controls"]:
        number = control["episode"]
        ep = episodes[number]
        start, end = [round(ep[PREFIX + key] * 1_000_000) for key in ("from_timestamp", "to_timestamp")]
        first, stop = ep["dataset_from_index"], ep["dataset_to_index"]
        if [first, stop] != control["rows"] or [start, end] != control["videoUs"]:
            raise ValueError(f"轨迹 {number} 与基准区间不一致")
        for row in [first, stop - 1]:
            timestamp = data["timestamp"][row].as_py()
            position = start + round((timestamp - data["timestamp"][first].as_py()) * 1_000_000)
            if not start <= pts[row] < end or abs(pts[row] - position) > 1_000_000 / info["fps"]:
                raise ValueError(f"{VIDEO} 轨迹 {number} 行 {row} 画面越界或偏差过大")
            edges.append({"episode": number, "row": row, "frameIndex": data["frame_index"][row].as_py(),
                          "timestampSeconds": timestamp, "videoUs": pts[row]})
    return {"revision": LOCK["revision"], "file": DATA, "episodes": len(counts), "frames": len(ids),
            "rowsByEpisodeIndex": lengths, "edges": edges, "differences": []}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    print(json.dumps(reference(parser.parse_args().source), indent=2))
