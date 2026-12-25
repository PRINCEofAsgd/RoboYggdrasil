"""从仓库根目录运行。每次复核使用临时端口和全新浏览器。"""
import argparse
import os
import socket
import subprocess
from pathlib import Path
from urllib.parse import urlsplit

from roboyggdrasil import studio

parser = argparse.ArgumentParser()
parser.add_argument("runs", type=Path)
parser.add_argument("output", type=Path)
parser.add_argument("cases", nargs="*", default=["first", "gap", "relaxed", "nan-action", "duplicate-time",
                                                 "missing-media", "paged", "no-ffmpeg"])
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
for case in args.cases:
    folder = args.runs / ("full" if case == "first" else "samples") / ("clean" if case == "no-ffmpeg" else case)
    baseline = {"first": "second", "gap": "relaxed", "relaxed": "gap"}.get(case)
    path = os.environ["PATH"]
    if case == "no-ffmpeg":
        # 只让 JAR 子进程看不到 ffmpeg，JAVA_HOME 仍指定 JDK 25。
        os.environ["PATH"] = str(Path(os.environ["JAVA_HOME"]) / "bin")
    with studio(folder, folder.parent / baseline if baseline else None) as (url, process):
        os.environ["PATH"] = path
        subprocess.run(["node", "studio/tests/smoke.mjs", url, folder, args.output / case], check=True)
    with socket.socket() as connection:
        assert connection.connect_ex(("127.0.0.1", urlsplit(url).port)) != 0, "复核退出后仍占用端口"
