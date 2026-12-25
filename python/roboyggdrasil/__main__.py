import argparse
import json
import sys
import webbrowser

from . import JobError, check, compare, import_dataset, studio


def percent(value):
    return "无数据" if value is None else f"{value:.2%}"


def main():
    parser = argparse.ArgumentParser(prog="roboyggdrasil")
    commands = parser.add_subparsers(dest="command", required=True)
    ingest = commands.add_parser("import", help="导入 LeRobot v3.0 目录")
    ingest.add_argument("directory")
    ingest.add_argument("--manifest", required=True)
    ingest.add_argument("--source", required=True)
    ingest.add_argument("--revision", required=True)
    quality = commands.add_parser("quality", help="执行质检或比较报告").add_subparsers(dest="job", required=True)
    run = quality.add_parser("check")
    run.add_argument("manifest")
    run.add_argument("--output", required=True)
    run.add_argument("--from-episode", type=int)
    run.add_argument("--to-episode", type=int)
    run.add_argument("--rules", help="逗号分隔的规则编号")
    run.add_argument("--version", default="v1")
    run.add_argument("--tolerance-us", type=int)
    diff = quality.add_parser("compare")
    diff.add_argument("previous")
    diff.add_argument("current")
    inspect = commands.add_parser("inspect", help="启动只读 Studio，Ctrl+C 退出")
    inspect.add_argument("report")
    inspect.add_argument("--previous")
    inspect.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    try:
        if args.command == "import":
            print(import_dataset(args.directory, args.manifest, source=args.source, revision=args.revision))
        elif args.command == "inspect":
            with studio(args.report, args.previous) as (url, process):
                print(url, flush=True)
                if not args.no_browser:
                    webbrowser.open(url)
                return process.wait()
        elif args.job == "compare":
            print(json.dumps(compare(args.previous, args.current), ensure_ascii=False, indent=2))
        else:
            params = {} if args.tolerance_us is None else {"Q03": {"toleranceUs": args.tolerance_us}}
            report = check(args.manifest, args.output, from_episode=args.from_episode, to_episode=args.to_episode,
                           rules=args.rules.split(",") if args.rules else None, version=args.version, parameters=params)
            s = report.summary
            print(report.directory)
            print(f"轨迹 {s['episodes']}  帧 {s['frames']}  完成 {s['completed']}/{s['required']}  "
                  f"覆盖率 {percent(s['coverageRate'])}  通过率 {percent(s['passRate'])}  异常 {s['findingCount']}")
            print("  ".join(f"{key} {value}" for key, value in s["byRule"].items()))
    except (JobError, OSError, ValueError) as exc:
        print(exc, file=sys.stderr)
        return 2
    except KeyboardInterrupt:
        return 0
    return 0


if __name__ == "__main__":
    sys.exit(main())
