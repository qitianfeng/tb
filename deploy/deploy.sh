#!/usr/bin/env bash
# 本地沙箱部署：构建后端产物，启动临时 MySQL/Redis 与 Spring Boot 服务，
# 执行全链路冒烟验证，并在退出时清理临时实例与数据。
# 真实生产部署（外部数据库、镜像发布、域名/网关切换）需由运维按 sdd/12-release-notes.md 执行。
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -d /workspace/.tools/jdk ]; then
  export JAVA_HOME=/workspace/.tools/jdk
  export PATH="$JAVA_HOME/bin:/workspace/.tools/maven/bin:$PATH"
  export MAVEN_OPTS="-Dmaven.repo.local=/workspace/.tools/m2"
fi

echo "[deploy] 构建后端包"
mvn -q -DskipTests package

echo "[deploy] 启动临时实例并执行部署后冒烟验证"
bash scripts/e2e/run-e2e.sh

echo "[deploy] 沙箱部署与冒烟验证完成"
