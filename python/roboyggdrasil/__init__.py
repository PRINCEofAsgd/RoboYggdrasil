"""本地 SDK。作业和媒体判定均由 Java 执行。"""
import json
import os
import shutil
import subprocess
import tempfile
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path


class JobError(RuntimeError):
    def __init__(self, code, message):
        self.code = code
        super().__init__(f"{code} {message}")


@dataclass(frozen=True)
class Report:
    directory: Path
    summary: dict


def _command():
    default = Path(__file__).resolve().parents[2] / "java/local-runner/target/roboyggdrasil.jar"
    jar = Path(os.environ.get("ROBOYGGDRASIL_JAR", default))
    home = os.getenv("JAVA_HOME")
    java = Path(home) / "bin" / ("java.exe" if os.name == "nt" else "java") if home else None
    if not java or not java.is_file():
        java = shutil.which("java")
    if not java:
        raise JobError("RUNTIME_MISSING", "未找到 Java，请配置 JDK 25")
    if not jar.is_file():
        raise JobError("RUNTIME_MISSING", "请构建本地执行器并设置 ROBOYGGDRASIL_JAR")
    return [str(java), "--enable-native-access=ALL-UNNAMED", "-jar", str(jar)]


def _response(line, exit_code=0, detail=""):
    try:
        result = json.loads(line)
        if not isinstance(result, dict):
            raise ValueError
    except ValueError as exc:
        raise JobError("PROCESS_FAILED", detail.strip()[-500:] or f"Java 未返回有效结果，退出码 {exit_code}") from exc
    if result.get("status") == "failed":
        raise JobError(result["code"], result["message"])
    if exit_code:
        raise JobError("PROCESS_FAILED", f"Java 退出码 {exit_code}")
    return result


def _run(kind, fields, *args):
    with tempfile.TemporaryDirectory(prefix="roboyggdrasil-") as directory:
        request = Path(directory) / "request.json"
        payload = {"formatVersion": 1, "type": kind, **fields}
        request.write_text(json.dumps(payload, allow_nan=False), encoding="utf8")
        try:
            result = subprocess.run([*_command(), str(request), *args], capture_output=True, encoding="utf8")
        except OSError as exc:
            raise JobError("PROCESS_FAILED", str(exc)) from exc
    return _response(result.stdout, result.returncode, result.stderr)


def import_dataset(directory, manifest, *, source, revision):
    result = _run("import", {"sourceDirectory": str(directory), "outputManifest": str(manifest)}, source, revision)
    return Path(result["manifest"])


def check(manifest, output, *, from_episode=None, to_episode=None, rules=None, version="v1", parameters=None):
    manifest = Path(manifest)
    if from_episode is None or to_episode is None:
        try:
            index = json.loads(manifest.with_name("index.json").read_text(encoding="utf8"))
            ids = [episode["id"]["episodeIndex"] for episode in index]
            if from_episode is None:
                from_episode = min(ids)
            if to_episode is None:
                to_episode = max(ids) + 1
        except (OSError, KeyError, TypeError, ValueError) as exc:
            raise JobError("INPUT_UNREADABLE", "无法读取轨迹索引") from exc
    config = dict(parameters or {})
    if rules is not None:
        config["rules"] = list(rules)
    result = _run("check", {"manifest": str(manifest), "reportDirectory": str(output),
                            "fromEpisode": from_episode, "toEpisode": to_episode,
                            "ruleVersion": version, "parameters": config})
    directory = Path(result["reportDirectory"])
    return Report(directory, json.loads((directory / "summary.json").read_text(encoding="utf8")))


def compare(previous, current):
    return _run("compare", {"previous": str(previous), "current": str(current)})["differences"]


@contextmanager
def studio(report, previous=None):
    args = [*_command(), "inspect", str(report)]
    if previous:
        args.append(str(previous))
    process = subprocess.Popen(args, stdout=subprocess.PIPE, encoding="utf8")
    try:
        result = _response(process.stdout.readline())
        if "url" not in result:
            raise JobError("PROCESS_FAILED", "Studio 启动失败")
        yield result["url"], process
    finally:
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
        process.stdout.close()
