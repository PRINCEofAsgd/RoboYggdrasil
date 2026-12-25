# 两次质检的比较结果

[数据包总览](README.md) · [质检报告](quality-report.md) → **比较结果**

重新检查同一份数据后，页面从两条异常变成一条，数据修好了吗？在缺帧例子中，原始数据没有变化，第二次检查放宽了时间容差。比较结果把**证据变化**和**检查条件变化**分开列出。

## 结果在哪里

比较需要两份完整报告。两边 `run.json` 中的 `source` 和 `revision` 必须相同。前一个目录是基线，后一个目录是本次结果。不要直接比较 `clean` 和 `gap`，它们是不同输入。即便都叫缺帧样本，`make demo` 的 `demo-gap-v1` 和 `make acceptance` 的 `small-gap` 也是不同修订标识。

| 使用方式 | 到哪里读结果 |
| --- | --- |
| `roboyggdrasil quality compare 上次目录 本次目录` | 终端输出一个 JSON 对象，默认不会在报告里生成新文件 |
| Python SDK 的 `compare(previous, current)` | 返回同样的字典。直接调用 JAR 时取返回对象中的 `differences` |
| `roboyggdrasil inspect 本次目录 --previous 上次目录` | 在 Studio 的“运行差异”中查看。注意当前报告在前 |
| `make acceptance` 或 `make acceptance-full` | [验收脚本](../../scripts/verify-local.py)把比较结果单独存为 JSON 文本 |

完成 [make setup](../development.md#构建本地工具) 后，在仓库根目录运行 `make acceptance`，查看终端打印的新目录。以下展示验收目录的结构，花括号表示同一组内的多种名称。

```text
runs/acceptance.<随机后缀>/
├── samples/
│   ├── input-<副本名>/        各自的导入包
│   ├── {clean,gap,duplicate-time,nan-action,missing-media}/
│   │                         各副本的默认质检报告
│   ├── relaxed/              用 input-gap 的清单放宽时间容差后生成的报告
│   ├── changes.json          gap → relaxed 的比较结果
│   ├── partial/summary.json  故意只保留汇总，验证不完整的报告会被拒绝
│   └── paged/                全量验收才有，零容差的分页测试报告
├── full/                     全量验收才有，使用固定修订的真实原件
│   ├── first-input/          第一次导入
│   ├── second-input/         第二次导入
│   ├── first/                第一次质检
│   ├── second/               第二次质检
│   └── comparison.json       first → second 的比较结果
└── screens/                  另外运行浏览器验收后保存的截图
```

要从命令行复查，按[手动运行说明](../development.md#手动运行原始命令)加载环境，将第一行换成实际目录。两条命令都读取现有报告。

```bash
out=runs/acceptance.XXXXXX
roboyggdrasil quality compare "$out/samples/gap" "$out/samples/relaxed"
roboyggdrasil inspect "$out/samples/relaxed" --previous "$out/samples/gap"
```

## 先对照两份报告

验收使用 `small/gap` 的同一份导入清单。轨迹 0 的文件行 1 和 2 始终记录着原帧 1、3，实测间隔约 200 毫秒。10 Hz 的标准间隔为 100 毫秒，偏差约 100 毫秒。

| 指标 | 上次 gap | 本次 relaxed |
| --- | ---: | ---: |
| Q03 容差 `toleranceUs` | 1,000 微秒（1 毫秒） | 120,000 微秒（120 毫秒） |
| 轨迹 0 的 Q03 | ISSUES，超过容差 | PASS，落在容差内 |
| 轨迹 0 的 Q02 | ISSUES，缺帧 | ISSUES，仍缺帧 |
| 异常条数 | 2 | 1 |
| 覆盖率 | 100% | 100% |
| 通过率 | 50% | 50% |

Q03 的警告消失了，但 Q02 仍阻断轨迹 0 通过。两次都是 2 条轨迹完成、1 条通过。

## 再看 changes.json 的六个数组

| 字段 | 数组元素 | 这次的实际结果 |
| --- | --- | --- |
| `added` | 本次才出现的可比异常 | 空 |
| `resolved` | 上次有、本次未再检出的可比异常 | 1 条，Q03 的 `interval` |
| `persistent` | 两次都有的异常，展示本次证据 | 1 条，Q02 的 `gap` |
| `incomparable` | 一边未检查、未完成或不适用，无法判定变化的证据 | 空 |
| `coverageChanges` | 一项检查的轨迹编号、规则和前后状态 | 1 项，轨迹 0 的 Q03 从 ISSUES 变为 PASS |
| `configurationChanges` | 规则编号和前后规则定义 | 1 项，Q03 的容差变化 |

前四个数组里的对象使用[异常明细字段](quality-report.md#异常明细怎么读)。只有两次都对同一轨迹、同一规则给出 PASS 或 ISSUES，证据才可比。匹配时看轨迹、文件、当前行和前一行、规则编号、问题类型、字段、维度和相机。例如第二次只选 Q02，旧的 Q03 证据就会进入 `incomparable`。

后两个数组中 `before` 表示上次，`after` 表示本次。未选中时对应值可为 `null`。`coverageChanges` 记录具体状态，`configurationChanges` 的前后值则是带版本和参数的规则定义。以下节选解释了为什么总覆盖率不变，仍有一项检查状态变化。

```json
{
  "coverageChanges": [
    {"episode": 0, "rule": "Q03", "before": "ISSUES", "after": "PASS"}
  ]
}
```

ISSUES 和 PASS 都代表已完成。反过来比较，原先消失的 Q03 会变成新增。真实固定修订的两次默认验收中，206 条轨迹都通过，两次均无异常，`full/comparison.json` 中六个数组都为空。更多实测结果见[本地验收基准](../local-verification.md)。
