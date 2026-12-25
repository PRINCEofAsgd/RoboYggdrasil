# 开发指南

## 首次启动

在仓库根目录运行 [Makefile](../Makefile) 中的命令。使用 GNU Make 3.81+ 和 POSIX Shell。只做 Java 开发时，安装 JDK 25 后执行下面两条命令即可。

```bash
make jdk
make java
```

`make jdk` 显示项目使用的 `JAVA_HOME`、`java`、`javac` 和 Maven 版本。`make java` 运行五个模块的基础验证。Maven Wrapper 3.3.4 首次从 Maven Central 下载 Maven 3.9.11 并校验 SHA-256，构建时缓存插件和依赖。无需安装系统 Maven 或下载数据集。

### 项目如何选择 Java

每个需要 Java 的 Make 目标都会加载 [java-env.sh](../scripts/java-env.sh)，检查 Java 和编译器的版本，再设置 `JAVA_HOME` 和 `PATH`。配置仅对子进程生效。即使终端默认使用 JDK 21，也无需修改 `~/.zshrc`。

- macOS 自动查找已安装的 JDK 25。其他 Unix 环境默认使用 `JAVA_HOME`。
- 可以用 `make jdk JDK25_HOME="/path/to/jdk-25"` 为单次命令指定目录。要连续使用多个目标，在当前终端执行 `export JDK25_HOME="/path/to/jdk-25"`，将路径换成实际安装目录。
- Windows 原生终端请将 `JAVA_HOME` 指向 JDK 25，并将其 `bin` 目录放在 PATH 首位，在 `java` 目录执行 `mvnw.cmd verify`。以下 Make 示例面向 Unix 环境。

## 构建本地工具

完整使用还需 Node.js 22+、npm、Python 3.11+、带 ffprobe、AV1 解码和 libx264 的 FFmpeg。浏览器需支持 H.264。

```bash
make setup
make demo
```

`make setup` 先构建 Studio，再由 Maven 将静态资源打入 JAR，并在仓库的 `.venv` 中安装 CLI 和样本依赖。首次创建虚拟环境可以指定解释器，例如 `make setup PYTHON=python3.14`。只构建 Java 时，若缺少 Studio 资源，复核界面不可用。

`make demo` 会复用小样本，在新的 `runs/demo.*` 目录生成报告并打开浏览器。按 Ctrl+C 结束服务。再次打开时使用 `make inspect REPORT="报告目录"`，将目录替换为终端打印的报告路径。Make 自动指定虚拟环境和 JAR，换终端后仍可直接运行。

### 手动运行原始命令

直接调用 Maven、CLI 或 SDK 时，每个新终端在仓库根目录加载一次环境。仅运行 Maven 时只需第一行。

```bash
. ./scripts/java-env.sh
. .venv/bin/activate
export ROBOYGGDRASIL_JAR="$PWD/java/local-runner/target/roboyggdrasil.jar"
```

第一行开头的点和空格让脚本在当前终端中执行，效果持续到关闭终端或重新配置。随后可以执行 `(cd java && ./mvnw verify)` 或[操作手册](user.md)中的命令。SDK 优先使用 `JAVA_HOME/bin/java`，找不到时回退到 PATH。安装 Python 包不会复制 JAR。

## 验证与构建

运行 `make help` 查看目标。选用与本次改动有关的命令。

| 命令 | 用途 |
| --- | --- |
| `make test` | 包含 setup，运行 Java 基础验证、Studio 和 SDK 单元测试 |
| `make core-test` | 仅验证 Core 的轨迹、段边界、JSON 样例与错误分类 |
| `make java` / `make java-offline` | 执行 Maven verify，后者使用离线缓存 |
| `make studio` | 单独安装并构建前端，不需要 Java |
| `make build` | 先构建前端再执行 Java 验证和打包 |
| `make python` | 只安装或更新虚拟环境中的 Python 包，不需要 Java |

Connect 使用 DuckDB JDBC 1.4.4.0 自带的原生库，需运行在该依赖支持的平台。基础测试默认跳过两项需要外部样本的回归测试。JDK 25 可能提示 JDBC 加载原生库，运行嵌入应用时可用 JVM 参数 `--enable-native-access=ALL-UNNAMED` 允许类路径中的原生调用。

## 接入回归

完成 `make setup` 后按需准备样本。`make samples` 生成离线小样本，`make samples-real` 首次联网下载固定修订。两者复用已生成的目录。已有原始数据时可按[样本说明](../fixtures/pusht/README.md)用 `--source` 生成 `generated/real`。

```bash
make samples-real
make regression
make regression-small
```

两个回归目标都核对固定修订 `real/clean`。`regression` 使用真实异常副本，`regression-small` 自动准备小样本异常副本并以 Maven 离线模式执行。Python 样本测试独立使用 `PUSHT_SOURCE`。

只有小样本时，可以仅验证异常副本。

```bash
make samples
. ./scripts/java-env.sh
(cd java && ./mvnw verify -Dpusht.samples="$PWD/../fixtures/pusht/generated/small")
```

## 本地验收

完成 `make setup` 后，用 `make acceptance` 验收小样本。需要完整验收时，先准备固定修订，再执行下面两条命令。将第二行的路径替换为第一行打印的实际目录。

```bash
make acceptance-full
make browser RUNS=runs/acceptance.XXXXXX
```

[本地验收脚本](../scripts/verify-local.py) 每次使用新目录。全量验收还会两次导入并检查固定修订，生成分页测试报告。[浏览器验收](../studio/tests/verify.py) 使用本机 Chrome 和 playwright-core，验证媒体降级和端口释放，截图保存在结果目录的 `screens/` 中。需允许本机回环通信。

只有小样本时，按[手动运行原始命令](#手动运行原始命令)加载环境，将 `out` 换成 `make acceptance` 打印的目录，再运行以下六组浏览器测试。

```bash
out=runs/acceptance.XXXXXX
python studio/tests/verify.py "$out" "$out/screens" gap relaxed nan-action duplicate-time missing-media no-ffmpeg
```

依赖和样本就绪后可断网复跑。前端可用 `npm_config_offline=true make studio`，Java 可用 `make java-offline`。若要离线重建 Python 环境，提前在已激活的环境中运行 `python -m pip wheel ./python -r fixtures/pusht/requirements.txt -w runs/wheels`。在相同平台和 Python 版本的新虚拟环境中运行 `python -m pip install --no-index --find-links runs/wheels roboyggdrasil pyarrow==23.0.1`。实测环境和结果见[验收记录](local-verification.md)。

## OpenSpec

项目已初始化。可使用已安装的 `openspec`，也可在当前终端定义以下函数，按需从 npm 缓存调用已验证的版本，无需全局安装。

```bash
openspec() { npx --yes @fission-ai/openspec@2.4.1 "$@"; }
openspec list --specs
openspec validate --all --strict
```

新建变更和使用模板见[变更指南](../openspec/project.md)。
