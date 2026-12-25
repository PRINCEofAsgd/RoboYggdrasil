"""验证已安装的 SDK、可执行 JAR、固定样本、比较和报告完整性。在仓库根目录执行。"""

import argparse
import json
from pathlib import Path
import shutil
import subprocess

import roboyggdrasil as sdk


def read(file):
    return json.loads(file.read_text(encoding="utf8"))


def verify_small():
    for case, expected in {"clean": 0, "gap": 2, "nan-action": 1, "duplicate-time": 3, "missing-media": 2}.items():
        manifest = sdk.import_dataset(fixtures / "small" / case, samples / ("input-" + case) / "manifest.json",
                                      source="synthetic", revision="small-" + case)
        report = sdk.check(manifest, samples / case)
        summary = report.summary
        print(case, summary, flush=True)
        assert summary["findingCount"] == expected
        assert summary["completed"] == (0 if case == "missing-media" else 2)
        if case == "missing-media":
            assert summary["passRate"] is None and summary["states"]["INCOMPLETE"] == 2
        if case == "nan-action":
            item = json.loads((report.directory / "findings.jsonl").read_text())
            assert (item["field"], item["dimension"], item["row"], item["actual"]) == ("action", 1, 7, "NaN")
    gap = samples / "gap"
    relaxed = samples / "relaxed"
    sdk.check(samples / "input-gap/manifest.json", relaxed, parameters={"Q03": {"toleranceUs": 120000}})
    forward = sdk.compare(gap, relaxed)
    backward = sdk.compare(relaxed, gap)
    assert forward["resolved"] == backward["added"] and forward["persistent"] == backward["persistent"]
    assert [f["rule"] for f in forward["resolved"]] == ["Q03"]
    assert [f["rule"] for f in forward["persistent"]] == ["Q02"]
    (samples / "changes.json").write_text(json.dumps(forward, ensure_ascii=False, indent=2))
    partial = samples / "partial"
    partial.mkdir()
    shutil.copy(gap / "summary.json", partial)
    try:
        sdk.compare(gap, partial)
    except sdk.JobError as exc:
        assert exc.code == "INPUT_UNREADABLE"
    else:
        raise AssertionError("未完成的报告被接受")
    bad = subprocess.run(["roboyggdrasil", "quality", "check", samples / "input-gap/manifest.json",
                          "--output", samples / "rejected", "--tolerance-us", "-1"], capture_output=True, text=True)
    assert bad.returncode == 2 and "INVALID_REQUEST" in bad.stderr and not (samples / "rejected").exists()


def verify_full():
    source = fixtures / "real/clean"
    lock = read(Path("fixtures/pusht/source.json"))
    full = args.runs / "full"
    for name in ("first", "second"):
        path = full / (name + "-input") / "manifest.json"
        sdk.import_dataset(source, path, source=lock["dataset"], revision=lock["revision"])
        report = sdk.check(path, full / name)
        print(name, report.summary, flush=True)
        assert (report.summary["episodes"], report.summary["frames"]) == (206, 25650)
        assert report.summary["completed"] == 206
    for name in ("manifest.json", "index.json", "summary.json"):
        assert read(full / "first-input" / name) == read(full / "second-input" / name), name
    for name in ("coverage.json", "summary.json"):
        assert read(full / "first" / name) == read(full / "second" / name), name
    diff = sdk.compare(full / "first", full / "second")
    (full / "comparison.json").write_text(json.dumps(diff, ensure_ascii=False, indent=2))
    assert not any(diff[k] for k in ("added", "resolved", "coverageChanges", "configurationChanges", "incomparable"))
    assert (full / "first/findings.jsonl").read_bytes() == (full / "second/findings.jsonl").read_bytes()
    # 用零容差放大 float32 时钟偏差，供界面分页和筛选对照。
    sdk.check(full / "first-input/manifest.json", samples / "paged", to_episode=2,
              parameters={"Q03": {"toleranceUs": 0}})


parser = argparse.ArgumentParser()
parser.add_argument("runs", type=Path, help="新的结果目录")
parser.add_argument("--full", action="store_true", help="另运行全量固定修订两次")
args = parser.parse_args()
fixtures = Path("fixtures/pusht/generated")
samples = args.runs / "samples"
verify_small()
if args.full:
    verify_full()
