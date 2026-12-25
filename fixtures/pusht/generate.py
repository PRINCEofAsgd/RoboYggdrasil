"""制作 LeRobot v3 对照目录。只有显式指定 --download 时访问网络。"""

import argparse
import hashlib
import json
import shutil
import subprocess
import tempfile
import urllib.request
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

LOCK = json.loads(Path(__file__).with_name("source.json").read_text(encoding="utf8"))
DATA = "data/chunk-000/file-000.parquet"
EPISODES = "meta/episodes/chunk-000/file-000.parquet"
TASKS = "meta/tasks.parquet"
INFO = "meta/info.json"
CAMERA = "observation.image"
PREFIX = f"videos/{CAMERA}/"
VIDEO = PREFIX + "chunk-000/file-000.mp4"


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, allow_nan=False) + "\n", encoding="utf8")


def digests(root):
    return {file.relative_to(root).as_posix(): hashlib.sha256(file.read_bytes()).hexdigest()
            for file in sorted(root.rglob("*")) if file.is_file()}


def pinned(root, source):
    base = f"https://huggingface.co/datasets/{LOCK['dataset']}/resolve/{LOCK['revision']}/"
    for name, expected in LOCK["sha256"].items():
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        if source is None:
            with urllib.request.urlopen(base + name, timeout=60) as response, path.open("xb") as out:
                shutil.copyfileobj(response, out)
        else:
            shutil.copyfile(source / name, path)
        if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
            raise ValueError(f"固定修订校验失败 {name}")


def synthetic(root):
    for name in (DATA, EPISODES, VIDEO):
        (root / name).parent.mkdir(parents=True, exist_ok=True)
    task = "Synthetic PushT control"
    pq.write_table(pa.table({"task_index": [0], "__index_level_0__": [task]}), root / TASKS)
    rows = []
    episodes = []
    for episode in range(2):
        start = len(rows)
        for frame in range(5):
            rows.append({"observation.state": [episode, frame], "action": [frame, frame + 1],
                         "episode_index": episode, "frame_index": frame, "timestamp": frame / 10,
                         "next.reward": frame / 4, "next.done": frame == 4, "next.success": frame == 4,
                         "index": len(rows), "task_index": 0})
        episodes.append({
            "episode_index": episode, "length": 5, "tasks": [task],
            "dataset_from_index": start, "dataset_to_index": len(rows),
            "data/chunk_index": 0, "data/file_index": 0,
            "meta/episodes/chunk_index": 0, "meta/episodes/file_index": 0,
            PREFIX + "chunk_index": 0, PREFIX + "file_index": 0,
            PREFIX + "from_timestamp": start / 10, PREFIX + "to_timestamp": len(rows) / 10,
        })
    vector = pa.list_(pa.float32(), 2)
    schema = pa.schema({"observation.state": vector, "action": vector,
                        "episode_index": pa.int64(), "frame_index": pa.int64(), "timestamp": pa.float32(),
                        "next.reward": pa.float32(), "next.done": pa.bool_(), "next.success": pa.bool_(),
                        "index": pa.int64(), "task_index": pa.int64()})
    pq.write_table(pa.Table.from_pylist(rows, schema=schema), root / DATA)
    pq.write_table(pa.Table.from_pylist(episodes), root / EPISODES)
    features = {}
    for field in schema:
        is_vector = field.type == vector
        dtype = "float32" if is_vector or field.type == pa.float32() else str(field.type)
        features[field.name] = {"dtype": dtype, "shape": [2 if is_vector else 1], "names": None, "fps": 10}
    features[CAMERA] = {
        "dtype": "video", "shape": [96, 96, 3], "names": ["height", "width", "channel"],
        "video_info": {"video.fps": 10.0, "video.codec": "h264", "video.pix_fmt": "yuv420p",
                       "video.is_depth_map": False, "has_audio": False},
    }
    write_json(root / INFO, {
        "codebase_version": "v3.0", "robot_type": "synthetic", "total_episodes": 2,
        "total_frames": len(rows), "total_tasks": 1, "chunks_size": 1000, "fps": 10,
        "splits": {"train": "0:2"}, "features": features,
        "data_path": "data/chunk-{chunk_index:03d}/file-{file_index:03d}.parquet",
        "video_path": "videos/{video_key}/chunk-{chunk_index:03d}/file-{file_index:03d}.mp4",
    })
    subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=96x96:rate=10",
                    "-frames:v", "10", "-an", "-c:v", "libx264", "-threads", "1", str(root / VIDEO)],
                   check=True)


def controls(episodes):
    return [{"episode": ep["episode_index"], "rows": [ep["dataset_from_index"], ep["dataset_to_index"]],
             "videoUs": [round(ep[PREFIX + key] * 1_000_000) for key in ("from_timestamp", "to_timestamp")]}
            for ep in episodes[:2]]


def variants(root):
    clean = root / "clean"
    data = pq.read_table(clean / DATA)
    metadata = pq.read_table(clean / EPISODES)
    episodes = metadata.to_pylist()
    info = json.loads((clean / INFO).read_text())
    action_row = episodes[1]["dataset_from_index"] + 2
    expected = {
        "gap": {"file": DATA, "episode": 0, "deletedRow": 2, "deletedFrame": 2,
                "rows": [1, 2], "frames": [1, 3], "hits": ["Q02:gap", "Q03:interval"]},
        "duplicate-time": {"file": DATA, "episode": 0, "row": 2, "timestampFromRow": 1,
                           "hits": ["Q03:duplicate", "Q03:interval"]},
        "nan-action": {"file": DATA, "episode": 1, "row": action_row, "frame": 2,
                       "field": "action", "dimension": 1, "hits": ["Q04:NaN"]},
        "missing-media": {"file": VIDEO, "camera": CAMERA,
                          "episodes": [ep["episode_index"] for ep in episodes],
                          "hits": ["Q01:missing", "Q05:incomplete"]},
    }
    for name in expected:
        shutil.copytree(clean, root / name)

    # 重算物理位置和连续全局索引，保留原始帧号、时间戳与视频边界。
    gap = root / "gap"
    shortened = pa.concat_tables([data.slice(0, 2), data.slice(3)])
    shortened = shortened.set_column(data.schema.get_field_index("index"), data.schema.field("index"),
                                     pa.array(range(len(shortened)), type=pa.int64()))
    pq.write_table(shortened, gap / DATA)
    episodes[0]["length"] -= 1
    for ep in episodes:
        if ep["dataset_from_index"] > 2:
            ep["dataset_from_index"] -= 1
        ep["dataset_to_index"] -= 1
    pq.write_table(pa.Table.from_pylist(episodes, schema=metadata.schema), gap / EPISODES)
    info["total_frames"] -= 1
    write_json(gap / INFO, info)
    expected["gap"]["controls"] = controls(episodes)

    for name, column in [("duplicate-time", "timestamp"), ("nan-action", "action")]:
        values = data[column].to_pylist()
        if column == "timestamp":
            values[2] = values[1]
        else:
            values[action_row][1] = float("nan")
        field = data.schema.field(column)
        changed = data.set_column(data.schema.get_field_index(column), field, pa.array(values, type=field.type))
        pq.write_table(changed, root / name / DATA)
    (root / "missing-media" / VIDEO).unlink()
    return expected


def generate(output, source=None, download=False):
    output = output.resolve()
    if output.exists():
        raise FileExistsError(output)
    if source and output.is_relative_to(source.resolve()):
        raise ValueError("输出不能位于原件目录内")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temp:
        root = Path(temp) / "samples"
        clean = root / "clean"
        if source or download:
            pinned(clean, source)
        else:
            synthetic(clean)
        before = digests(clean)
        pair = controls(pq.read_table(clean / EPISODES).slice(0, 2).to_pylist())
        if (source or download) and pair != LOCK["controls"]:
            raise ValueError("相邻轨迹与固定修订不符")
        cases = variants(root)
        if before != digests(clean) or (source and any(
                hashlib.sha256((source / name).read_bytes()).hexdigest() != digest
                for name, digest in before.items())):
            raise ValueError("原件已改变")
        write_json(root / "expected.json", {
            "revision": LOCK["revision"] if source or download else "synthetic-v1",
            "sha256": before, "controls": pair, "cases": cases,
        })
        root.rename(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="尚不存在的输出目录")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--source", type=Path, help="已下载的固定修订目录")
    mode.add_argument("--download", action="store_true", help="下载并校验固定修订")
    args = parser.parse_args()
    generate(args.output, args.source, args.download)
