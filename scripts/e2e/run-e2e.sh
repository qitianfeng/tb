#!/usr/bin/env bash
# 端到端测试统一入口（Node 脚本 + 真实 MySQL 8 + Redis 7 + 完整 Spring Boot 应用）。
#
# 运行模式：
#   1. 已设置 TB_E2E_BASE_URL：直接对既有后端执行 scripts/e2e/run.mjs（需同时提供
#      TB_ADMIN_PHONE / TB_ADMIN_PASSWORD / TB_PAYMENT_CALLBACK_SECRET；脚本不启动/停止任何服务）。
#   2. 否则：构建并启动临时 MySQL/Redis 与后端（随机端口），注入缩短后的超时配置，
#      执行 E2E 后在退出时停止进程、删除临时目录（测试数据随临时库销毁）。
#      依赖优先使用 Docker（mysql:8.0 / redis:7），否则使用本地 mysqld/redis-server
#      （支持 TB_E2E_TOOLS_DIR 或仓库上级/根目录 .tools 中的本地工具链）。
#
# 用法：
#   bash scripts/e2e/run-e2e.sh
#   TB_E2E_BASE_URL=http://localhost:8080 TB_ADMIN_PHONE=... TB_ADMIN_PASSWORD=... \
#     TB_PAYMENT_CALLBACK_SECRET=... bash scripts/e2e/run-e2e.sh
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

EXTERNAL_BASE="${TB_E2E_BASE_URL:-}"

TOOLS_DIR="${TB_E2E_TOOLS_DIR:-${TB_IT_TOOLS_DIR:-}}"
if [ -z "$TOOLS_DIR" ]; then
  for candidate in "$ROOT_DIR/../.tools" "$ROOT_DIR/.tools"; do
    if [ -d "$candidate" ]; then TOOLS_DIR="$candidate"; break; fi
  done
fi
if [ -n "$TOOLS_DIR" ] && [ -d "$TOOLS_DIR" ]; then
  if [ -x "$TOOLS_DIR/jdk/bin/java" ]; then
    export JAVA_HOME="$TOOLS_DIR/jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
  fi
  if [ -x "$TOOLS_DIR/maven/bin/mvn" ]; then
    export PATH="$TOOLS_DIR/maven/bin:$PATH"
  fi
  for libdir in "$TOOLS_DIR/rootfs/usr/lib/x86_64-linux-gnu" "$TOOLS_DIR/rootfs/lib/x86_64-linux-gnu" "$TOOLS_DIR/mysql/lib/private"; do
    if [ -d "$libdir" ]; then
      export LD_LIBRARY_PATH="$libdir${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
    fi
  done
  if [ -d "$TOOLS_DIR/m2" ]; then
    export MAVEN_OPTS="${MAVEN_OPTS:+$MAVEN_OPTS }-Dmaven.repo.local=$TOOLS_DIR/m2"
  fi
  echo "[e2e] 使用本地工具链：$TOOLS_DIR"
fi

if ! command -v node >/dev/null 2>&1; then
  echo "未找到 node，无法执行 E2E 脚本" >&2
  exit 1
fi

if [ -n "$EXTERNAL_BASE" ]; then
  echo "[e2e] 使用外部后端：$EXTERNAL_BASE"
  exec node scripts/e2e/run.mjs
fi

TMP_DIR=""
APP_PID=""
LOCAL_MYSQL_PID=""
LOCAL_REDIS_PID=""
DOCKER_MYSQL_CID=""
DOCKER_REDIS_CID=""

free_port() {
  node -e "const net=require('net');const s=net.createServer();s.listen(0,'127.0.0.1',()=>{console.log(s.address().port);s.close();});"
}

wait_port() {
  local port="$1" name="$2"
  for _ in $(seq 1 180); do
    if (exec 3<>"/dev/tcp/127.0.0.1/${port}") 2>/dev/null; then
      exec 3>&-
      return 0
    fi
    sleep 0.5
  done
  echo "等待 ${name} 端口 ${port} 超时" >&2
  return 1
}

cleanup() {
  local code=$?
  set +e
  if [ -n "$APP_PID" ]; then kill "$APP_PID" 2>/dev/null; wait "$APP_PID" 2>/dev/null; fi
  if [ -n "$LOCAL_MYSQL_PID" ]; then kill "$LOCAL_MYSQL_PID" 2>/dev/null; wait "$LOCAL_MYSQL_PID" 2>/dev/null; fi
  if [ -n "$LOCAL_REDIS_PID" ]; then kill "$LOCAL_REDIS_PID" 2>/dev/null; wait "$LOCAL_REDIS_PID" 2>/dev/null; fi
  if [ -n "$DOCKER_MYSQL_CID" ]; then docker rm -f "$DOCKER_MYSQL_CID" >/dev/null 2>&1; fi
  if [ -n "$DOCKER_REDIS_CID" ]; then docker rm -f "$DOCKER_REDIS_CID" >/dev/null 2>&1; fi
  if [ -n "$TMP_DIR" ] && [ -d "$TMP_DIR" ] && case "$TMP_DIR" in "${TMPDIR:-/tmp}"/tb-e2e.*) true ;; *) false ;; esac; then
    rm -rf "$TMP_DIR"
  fi
  exit "$code"
}
trap cleanup EXIT INT TERM

TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/tb-e2e.XXXXXX")"
APP_LOG="$TMP_DIR/app.log"

if docker info >/dev/null 2>&1; then
  echo "[e2e] Docker 可用，启动临时 mysql:8.0 / redis:7 容器"
  DOCKER_MYSQL_CID="$(docker run -d --rm \
    -e MYSQL_DATABASE=tb_e2e -e MYSQL_USER=tb -e MYSQL_PASSWORD=tb_e2e_pass -e MYSQL_ROOT_PASSWORD=root_pass \
    -p 127.0.0.1::3306 mysql:8.0 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci)"
  MYSQL_READY=0
  for _ in $(seq 1 120); do
    if docker exec "$DOCKER_MYSQL_CID" mysqladmin ping -h 127.0.0.1 -uroot -proot_pass --silent >/dev/null 2>&1; then
      MYSQL_READY=1
      break
    fi
    sleep 1
  done
  if [ "$MYSQL_READY" != "1" ]; then
    echo "MySQL 容器未在 120 秒内就绪" >&2
    docker logs "$DOCKER_MYSQL_CID" >&2 || true
    exit 1
  fi
  MYSQL_PORT="$(docker port "$DOCKER_MYSQL_CID" 3306/tcp | head -1 | sed 's/.*://')"
  DOCKER_REDIS_CID="$(docker run -d --rm -p 127.0.0.1::6379 redis:7)"
  REDIS_PORT="$(docker port "$DOCKER_REDIS_CID" 6379/tcp | head -1 | sed 's/.*://')"
  wait_port "$MYSQL_PORT" "MySQL"
  wait_port "$REDIS_PORT" "Redis"
  DB_USER="tb"
  DB_PASSWORD="tb_e2e_pass"
else
  MYSQLD_BIN="${TB_E2E_MYSQLD:-$(command -v mysqld || true)}"
  if [ -z "$MYSQLD_BIN" ] && [ -n "$TOOLS_DIR" ] && [ -x "$TOOLS_DIR/mysql/bin/mysqld" ]; then
    MYSQLD_BIN="$TOOLS_DIR/mysql/bin/mysqld"
  fi
  REDIS_BIN="${TB_E2E_REDIS_SERVER:-$(command -v redis-server || true)}"
  if [ -z "$REDIS_BIN" ] && [ -n "$TOOLS_DIR" ] && [ -x "$TOOLS_DIR/redis/redis-server" ]; then
    REDIS_BIN="$TOOLS_DIR/redis/redis-server"
  fi
  if [ -z "$MYSQLD_BIN" ] || [ ! -x "$MYSQLD_BIN" ] || [ -z "$REDIS_BIN" ] || [ ! -x "$REDIS_BIN" ]; then
    echo "未找到可用的 MySQL/Redis：请提供外部后端（TB_E2E_BASE_URL）、启用 Docker，或设置 TB_E2E_MYSQLD 与 TB_E2E_REDIS_SERVER" >&2
    exit 1
  fi
  echo "[e2e] Docker 不可用，使用本地 mysqld/redis-server 启动临时实例"
  MYSQL_BIN_DIR="$(cd "$(dirname "$MYSQLD_BIN")" && pwd)"
  MYSQL_BASEDIR="$(cd "$(dirname "$MYSQLD_BIN")/.." && pwd)"
  MYSQL_PORT="$(free_port)"
  REDIS_PORT="$(free_port)"
  mkdir -p "$TMP_DIR/mysql-data" "$TMP_DIR/redis"
  "$MYSQLD_BIN" --initialize-insecure --basedir="$MYSQL_BASEDIR" --datadir="$TMP_DIR/mysql-data" \
    --user="$(id -un)" >"$TMP_DIR/mysql-init.log" 2>&1
  "$MYSQLD_BIN" --basedir="$MYSQL_BASEDIR" --datadir="$TMP_DIR/mysql-data" --user="$(id -un)" \
    --port="$MYSQL_PORT" --bind-address=127.0.0.1 --socket="$TMP_DIR/mysql.sock" \
    --pid-file="$TMP_DIR/mysql.pid" --log-error="$TMP_DIR/mysql.err" --mysqlx=0 --skip-log-bin \
    >"$TMP_DIR/mysql.out" 2>&1 &
  LOCAL_MYSQL_PID=$!
  wait_port "$MYSQL_PORT" "MySQL"
  "$MYSQL_BIN_DIR/mysql" --socket="$TMP_DIR/mysql.sock" -uroot \
    -e "CREATE DATABASE tb_e2e CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" >/dev/null
  "$REDIS_BIN" --port "$REDIS_PORT" --bind 127.0.0.1 --dir "$TMP_DIR/redis" --save '' --appendonly no \
    --logfile "$TMP_DIR/redis.log" >"$TMP_DIR/redis.out" 2>&1 &
  LOCAL_REDIS_PID=$!
  wait_port "$REDIS_PORT" "Redis"
  DB_USER="root"
  DB_PASSWORD=""
fi

export TB_ADMIN_PHONE="${TB_ADMIN_PHONE:-13800000001}"
export TB_ADMIN_PASSWORD="${TB_ADMIN_PASSWORD:-Admin12345}"
export TB_PAYMENT_CALLBACK_SECRET="${TB_PAYMENT_CALLBACK_SECRET:-$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")}"
export TB_JWT_SECRET="${TB_JWT_SECRET:-$(node -e "console.log(require('crypto').randomBytes(32).toString('hex'))")}"

JAR="tb-app/target/tb-app.jar"
if [ "${TB_E2E_SKIP_BUILD:-0}" != "1" ]; then
  echo "[e2e] 构建后端：mvn -q -DskipTests package"
  mvn -q -DskipTests package
fi
if [ ! -f "$JAR" ]; then
  echo "未找到后端构建产物：$JAR（请先执行 mvn -q -DskipTests package）" >&2
  exit 1
fi

APP_PORT="${TB_E2E_APP_PORT:-$(free_port)}"
export SERVER_PORT="$APP_PORT"
export SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/tb_e2e?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true"
export SPRING_DATASOURCE_USERNAME="$DB_USER"
export SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD"
export SPRING_DATA_REDIS_HOST=127.0.0.1
export SPRING_DATA_REDIS_PORT="$REDIS_PORT"
export TB_E2E_BASE_URL="http://127.0.0.1:${APP_PORT}"
export TB_E2E_TIME_WAIT_MS="${TB_E2E_TIME_WAIT_MS:-45000}"
export TB_E2E_POLL_INTERVAL_MS="${TB_E2E_POLL_INTERVAL_MS:-500}"

APP_ARGS=(
  "--server.port=${APP_PORT}"
  "--tb.trade.payment-timeout=${TB_E2E_PAYMENT_TIMEOUT:-12s}"
  "--tb.trade.timeout-close-interval=${TB_E2E_TIMEOUT_CLOSE_INTERVAL:-PT2S}"
  "--tb.trade.auto-confirm-days=${TB_E2E_AUTO_CONFIRM:-12s}"
  "--tb.trade.auto-confirm-interval=${TB_E2E_AUTO_CONFIRM_INTERVAL:-PT2S}"
  "--tb.refund.merchant-deadline=${TB_E2E_MERCHANT_DEADLINE:-12s}"
  "--tb.refund.arbitration-interval=${TB_E2E_ARBITRATION_INTERVAL:-PT2S}"
  "--tb.logistics.speed-factor=1440"
)

echo "[e2e] 启动后端（端口 ${APP_PORT}，临时 MySQL ${MYSQL_PORT} / Redis ${REDIS_PORT}）"
java -jar "$JAR" "${APP_ARGS[@]}" >"$APP_LOG" 2>&1 &
APP_PID=$!

READY=0
for _ in $(seq 1 180); do
  if ! kill -0 "$APP_PID" 2>/dev/null; then
    echo "[e2e] 后端进程提前退出，日志尾部：" >&2
    tail -n 80 "$APP_LOG" | sed -E 's/(password|secret|token)=[^ ]+/\1=***/Ig' >&2 || true
    exit 1
  fi
  if curl -fsS "http://127.0.0.1:${APP_PORT}/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
    READY=1
    break
  fi
  sleep 0.5
done
if [ "$READY" != "1" ]; then
  echo "[e2e] 后端健康检查超时，日志尾部：" >&2
  tail -n 80 "$APP_LOG" | sed -E 's/(password|secret|token)=[^ ]+/\1=***/Ig' >&2 || true
  exit 1
fi

set +e
node scripts/e2e/run.mjs
CODE=$?
set -e
echo "[e2e] 退出码：${CODE}"
exit "$CODE"
