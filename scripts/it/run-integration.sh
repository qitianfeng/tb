#!/usr/bin/env bash
# 集成测试统一入口（真实 MySQL 8 + Redis 7 + 完整 Spring Boot 应用）。
#
# 运行模式：
#   1. 已设置 TB_IT_DB_URL：直接使用外部 MySQL/Redis（需同时提供 TB_IT_DB_USER/PASSWORD、
#      TB_IT_REDIS_HOST/PORT；脚本不启动/停止任何服务）。
#   2. 否则若 Docker daemon 可用：启动临时 mysql:8.0 与 redis:7 容器，测试结束后删除。
#   3. 否则若本机存在 mysqld 与 redis-server（或通过 TB_IT_MYSQLD / TB_IT_REDIS_SERVER 指定）：
#      在临时目录初始化并启动本地实例，测试结束后停止并清理。
#   4. 以上均不可用时以非零退出，不会静默跳过集成测试。
#
# 本地工具链：若设置了 TB_IT_TOOLS_DIR，或仓库上级目录/仓库根目录存在 .tools 目录，
# 则优先使用其中的 jdk/、maven/、mysql/、redis/、rootfs/（libaio）与 m2/（本地仓库），
# 便于在无 Docker、无系统级 MySQL/Redis 的沙箱中重复执行。
#
# 用法：
#   sh scripts/it/run-integration.sh
#   TB_IT_MYSQLD=/opt/mysql8/bin/mysqld TB_IT_REDIS_SERVER=/path/redis-server sh scripts/it/run-integration.sh
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

TOOLS_DIR="${TB_IT_TOOLS_DIR:-}"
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
  echo "[it] 使用本地工具链：$TOOLS_DIR"
fi

TMP_DIR=""
LOCAL_MYSQL_PID=""
LOCAL_REDIS_PID=""
DOCKER_MYSQL_CID=""
DOCKER_REDIS_CID=""

free_port() {
  python3 - <<'PY'
import socket
s = socket.socket()
s.bind(("127.0.0.1", 0))
print(s.getsockname()[1])
s.close()
PY
}

wait_port() {
  local port="$1" name="$2"
  for _ in $(seq 1 120); do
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
  if [ -n "$LOCAL_MYSQL_PID" ]; then kill "$LOCAL_MYSQL_PID" 2>/dev/null; wait "$LOCAL_MYSQL_PID" 2>/dev/null; fi
  if [ -n "$LOCAL_REDIS_PID" ]; then kill "$LOCAL_REDIS_PID" 2>/dev/null; wait "$LOCAL_REDIS_PID" 2>/dev/null; fi
  if [ -n "$DOCKER_MYSQL_CID" ]; then docker rm -f "$DOCKER_MYSQL_CID" >/dev/null 2>&1; fi
  if [ -n "$DOCKER_REDIS_CID" ]; then docker rm -f "$DOCKER_REDIS_CID" >/dev/null 2>&1; fi
  if [ -n "$TMP_DIR" ] && [ -d "$TMP_DIR" ] && case "$TMP_DIR" in "${TMPDIR:-/tmp}"/tb-it.*) true ;; *) false ;; esac; then
    rm -rf "$TMP_DIR"
  fi
  exit "$code"
}
trap cleanup EXIT INT TERM

if [ -n "${TB_IT_DB_URL:-}" ]; then
  export TB_IT_DB_USER="${TB_IT_DB_USER:-tb}"
  export TB_IT_DB_PASSWORD="${TB_IT_DB_PASSWORD:-tb_it_pass}"
  export TB_IT_REDIS_HOST="${TB_IT_REDIS_HOST:-127.0.0.1}"
  export TB_IT_REDIS_PORT="${TB_IT_REDIS_PORT:-6379}"
  echo "[it] 使用外部 MySQL/Redis：${TB_IT_DB_URL}"
elif docker info >/dev/null 2>&1; then
  echo "[it] Docker 可用，启动临时 mysql:8.0 / redis:7 容器"
  DOCKER_MYSQL_CID="$(docker run -d --rm \
    -e MYSQL_DATABASE=tb_it -e MYSQL_USER=tb -e MYSQL_PASSWORD=tb_it_pass -e MYSQL_ROOT_PASSWORD=root_pass \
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
  export TB_IT_DB_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/tb_it?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true"
  export TB_IT_DB_USER=tb TB_IT_DB_PASSWORD=tb_it_pass
  export TB_IT_REDIS_HOST=127.0.0.1 TB_IT_REDIS_PORT="$REDIS_PORT"
else
  MYSQLD_BIN="${TB_IT_MYSQLD:-$(command -v mysqld || true)}"
  if [ -z "$MYSQLD_BIN" ] && [ -n "$TOOLS_DIR" ] && [ -x "$TOOLS_DIR/mysql/bin/mysqld" ]; then
    MYSQLD_BIN="$TOOLS_DIR/mysql/bin/mysqld"
  fi
  REDIS_BIN="${TB_IT_REDIS_SERVER:-$(command -v redis-server || true)}"
  if [ -z "$REDIS_BIN" ] && [ -n "$TOOLS_DIR" ] && [ -x "$TOOLS_DIR/redis/redis-server" ]; then
    REDIS_BIN="$TOOLS_DIR/redis/redis-server"
  fi
  if [ -z "$MYSQLD_BIN" ] || [ ! -x "$MYSQLD_BIN" ] || [ -z "$REDIS_BIN" ] || [ ! -x "$REDIS_BIN" ]; then
    echo "未找到可用的 MySQL/Redis：请提供 TB_IT_DB_URL（外部实例）、启用 Docker，或设置 TB_IT_MYSQLD 与 TB_IT_REDIS_SERVER" >&2
    exit 1
  fi
  echo "[it] Docker 不可用，使用本地 mysqld/redis-server 启动临时实例"
  TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/tb-it.XXXXXX")"
  mkdir -p "$TMP_DIR/mysql-data" "$TMP_DIR/redis"
  MYSQL_BASEDIR="$(cd "$(dirname "$MYSQLD_BIN")/.." && pwd)"
  MYSQL_PORT="$(free_port)"
  REDIS_PORT="$(free_port)"
  "$MYSQLD_BIN" --initialize-insecure --basedir="$MYSQL_BASEDIR" --datadir="$TMP_DIR/mysql-data" \
    --user="$(id -un)" >"$TMP_DIR/mysql-init.log" 2>&1
  "$MYSQLD_BIN" --basedir="$MYSQL_BASEDIR" --datadir="$TMP_DIR/mysql-data" --user="$(id -un)" \
    --port="$MYSQL_PORT" --bind-address=127.0.0.1 --socket="$TMP_DIR/mysql.sock" \
    --pid-file="$TMP_DIR/mysql.pid" --log-error="$TMP_DIR/mysql.err" --mysqlx=0 --skip-log-bin \
    >"$TMP_DIR/mysql.out" 2>&1 &
  LOCAL_MYSQL_PID=$!
  wait_port "$MYSQL_PORT" "MySQL"
  "$REDIS_BIN" --port "$REDIS_PORT" --bind 127.0.0.1 --dir "$TMP_DIR/redis" --save '' --appendonly no \
    --logfile "$TMP_DIR/redis.log" >"$TMP_DIR/redis.out" 2>&1 &
  LOCAL_REDIS_PID=$!
  wait_port "$REDIS_PORT" "Redis"
  export TB_IT_DB_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/tb_it?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true"
  export TB_IT_DB_USER=root TB_IT_DB_PASSWORD=""
  export TB_IT_REDIS_HOST=127.0.0.1 TB_IT_REDIS_PORT="$REDIS_PORT"
fi

echo "[it] 执行集成测试：mvn -q -pl tb-app -am -Pit verify"
mvn -q -pl tb-app -am -Pit verify
