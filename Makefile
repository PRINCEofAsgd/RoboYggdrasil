# 兼容 macOS 自带的 GNU Make 3.81。按目标加载环境，直接 make 只显示帮助。
SHELL := /bin/sh
.DEFAULT_GOAL := help
# macOS 的 python3 可能是系统自带的旧版本。仅创建虚拟环境时探测。
PYTHON ?= $(shell for py in python3 python3.14 python3.13 python3.12 python3.11; do \
	$$py -c 'import sys; sys.exit(sys.version_info < (3, 11))' 2>/dev/null && { echo $$py; break; }; done)
SAMPLES := fixtures/pusht/generated
VENV_PY := .venv/bin/python
JAVA_ENV := . ./scripts/java-env.sh
MVN := $(JAVA_ENV) && cd java && ./mvnw
# 验收脚本还会按命令名调用 CLI，保持它与 Python 来自同一个虚拟环境。
LOCAL_ENV := set -e; $(JAVA_ENV); \
	export PATH="$$PWD/.venv/bin:$$PATH" ROBOYGGDRASIL_JAR="$$PWD/java/local-runner/target/roboyggdrasil.jar"; \
	test -x .venv/bin/roboyggdrasil && test -f "$$ROBOYGGDRASIL_JAR" || { echo '请先执行 make setup' >&2; exit 1; }

.PHONY: help jdk java java-offline core-test studio python build setup test
.PHONY: samples samples-real regression regression-small demo inspect acceptance acceptance-full browser

help: ## 列出常用命令
	@awk -F ':.*## ' '/^[a-z-]+:.*## / {printf "  make %-18s %s\n", $$1, $$2}' Makefile

jdk: ## 查看项目实际使用的 JDK 和 Maven
	@$(JAVA_ENV) && echo "JAVA_HOME=$$JAVA_HOME" && java -version && javac -version && cd java && ./mvnw -v

java: ## 验证 Java 模块，无需 Node.js
	$(MVN) verify

java-offline: ## 使用本地缓存验证 Java 模块
	$(MVN) -o verify

core-test: ## 只测试 Core
	$(MVN) -pl core test

studio: ## 安装前端依赖并构建 Studio
	cd studio && npm ci && npm run build

build: studio ## 先构建 Studio，再验证并打包可执行 JAR
	$(MVN) verify

$(VENV_PY):
	@test -n "$(PYTHON)" || { echo '请安装 Python 3.11+ 或指定 PYTHON' >&2; exit 1; }
	"$(PYTHON)" -m venv .venv

python: $(VENV_PY) ## 创建或复用 .venv，安装 SDK、CLI 和样本依赖
	$(VENV_PY) -m pip install ./python -r fixtures/pusht/requirements.txt

setup: build python ## 准备完整本地工具

test: setup ## 完整构建并运行 Java、Studio 和 SDK 基础测试
	cd studio && npm test
	$(VENV_PY) -m unittest discover python/tests

samples: ## 生成或复用离线小样本
	@test -f $(SAMPLES)/small/expected.json || $(VENV_PY) fixtures/pusht/generate.py $(SAMPLES)/small

samples-real: ## 下载固定修订并生成副本，已准备时复用
	@test -f $(SAMPLES)/real/expected.json || $(VENV_PY) fixtures/pusht/generate.py $(SAMPLES)/real --download

regression: ## 对固定修订和真实异常副本执行接入回归
	$(MVN) verify -Dpusht.source="$$PWD/../$(SAMPLES)/real/clean" -Dpusht.samples="$$PWD/../$(SAMPLES)/real"

regression-small: samples ## 离线核对固定修订和小样本异常副本
	$(MVN) -o verify -Dpusht.source="$$PWD/../$(SAMPLES)/real/clean" -Dpusht.samples="$$PWD/../$(SAMPLES)/small"

demo: samples ## 导入缺帧样本、质检并启动 Studio，按 Ctrl+C 退出
	@$(LOCAL_ENV); \
	mkdir -p runs; out=$$(mktemp -d runs/demo.XXXXXX); \
	roboyggdrasil import $(SAMPLES)/small/gap --manifest "$$out/input/manifest.json" --source synthetic --revision demo-gap-v1; \
	roboyggdrasil quality check "$$out/input/manifest.json" --output "$$out/report"; \
	exec roboyggdrasil inspect "$$out/report"

export REPORT RUNS
inspect: ## 复核已有报告，指定 REPORT=报告目录
	@test -n "$$REPORT" || { echo '请指定 REPORT=报告目录' >&2; exit 1; }
	@$(LOCAL_ENV); exec roboyggdrasil inspect "$$REPORT"

acceptance acceptance-full: samples
	@$(LOCAL_ENV); \
	mkdir -p runs; out=$$(mktemp -d runs/acceptance.XXXXXX); \
	echo "本地验收目录 $$out"; \
	$(VENV_PY) scripts/verify-local.py "$$out" $(if $(filter acceptance-full,$@),--full)
acceptance: ## 验收小样本并输出新结果目录
acceptance-full: ## 另对已准备的固定修订验收两次

browser: ## 用 Chrome 验收全量结果，指定 RUNS=验收目录
	@test -n "$$RUNS" && test -f "$$RUNS/full/comparison.json" || { echo '请指定 RUNS=全量验收目录' >&2; exit 1; }
	@$(LOCAL_ENV); $(VENV_PY) studio/tests/verify.py "$$RUNS" "$$RUNS/screens"
