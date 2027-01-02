# 淘宝复刻 Phase 0/1：基础域与交易闭环 MVP

Java 17 + Spring Boot 3.3 模块化单体（10 个 Maven 模块）+ MySQL 8 + Redis 7 + Flyway，前端为三个独立的 Vue3 + Vite + Pinia 工程（买家 H5、商家工作台、平台后台）。

## 目录结构

```text
tb-common        公共底座（统一响应/异常/traceId/安全工具/SPI）
tb-user          账号、JWT、角色
tb-shop          店铺入驻、审核、运费
tb-catalog       类目、属性模板、商品、搜索、详情、库存
tb-trade         购物车、下单、幂等、状态机、发货、收货、超时关单
tb-payment       支付单、沙箱支付、回调验签与幂等
tb-refund        仅退款、仲裁、库存回补、迟到支付退款
tb-notification  站内信、短信 Mock
tb-admin         审计日志、看板
tb-app           启动装配、安全过滤链、Flyway 迁移、管理员种子
web/buyer-h5     买家 H5（默认 5173）
web/merchant     商家工作台（默认 5174）
web/admin        平台后台（默认 5175）
scripts/e2e      E2E 主流程与异常用例脚本
scripts/load     并发压测脚本
```

## 环境要求

- JDK 17（`java -version` 显示 17.x）
- Maven 3.9+
- Node.js ≥ 20、npm ≥ 10
- MySQL 8.0、Redis 7（推荐使用 `docker compose`）

## 1. 启动依赖

```bash
# 可选：使用 docker compose
docker compose up -d mysql redis
docker compose ps

# 无 compose 时的等价命令示例
docker run -d --name tb-mysql -p 3306:3306 -e MYSQL_DATABASE=tb -e MYSQL_USER=tb -e MYSQL_PASSWORD=<password> -e MYSQL_ROOT_PASSWORD=<root-password> mysql:8.0
docker run -d --name tb-redis -p 6379:6379 redis:7
```

## 2. 环境变量

复制 `.env.example` 为 `.env` 并填入本地值；仓库中不保存真实密钥。变量清单：

| 变量 | 用途 | 必填 |
|---|---|---|
| `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | MySQL 连接 | 是 |
| `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT` | Redis 连接（不可用时缓存/单飞降级） | 否 |
| `TB_JWT_SECRET` | JWT HS256 密钥（≥32 字节） | 是 |
| `TB_PAYMENT_CALLBACK_SECRET` | 支付回调 HMAC 密钥 | 是 |
| `TB_ADMIN_PHONE` / `TB_ADMIN_PASSWORD` | 管理员种子账号 | 是（首次启动） |
| `TB_SNOWFLAKE_WORKER_ID` | 雪花 workerId，单实例默认 0 | 否 |
| `TB_CORS_ORIGINS` | 允许的前端源，逗号分隔 | 否 |
| `TB_E2E_BASE_URL` | E2E 目标地址，默认 `http://localhost:8080` | 否 |

## 3. 后端构建与启动

```bash
# 编译打包
mvn -q -DskipTests package

# 先打包（含全部模块），再启动；空库自动执行 Flyway V1~V6 迁移
mvn -q -DskipTests package
java -jar tb-app/target/tb-app.jar

# 健康检查
curl -fsS http://localhost:8080/actuator/health
```

本地缩短时间参数：`--spring.profiles.active=local`（支付超时 1m、自动确认 1m、物流加速 1440、开启 demo 端点）。

## 4. 测试

```bash
# 单元测试 + 架构规则
mvn -q test

# 集成测试（完整 Spring Boot 应用 + 真实 MySQL 8 + Redis 7；入口脚本会准备/清理依赖）
bash scripts/it/run-integration.sh
# 等价于 check.sh integration；也可指向已存在的外部实例：
# TB_IT_DB_URL='jdbc:mysql://127.0.0.1:3306/tb_it?...' TB_IT_DB_USER=... TB_IT_DB_PASSWORD=... \
# TB_IT_REDIS_HOST=127.0.0.1 TB_IT_REDIS_PORT=6379 bash scripts/it/run-integration.sh
```

## 5. 前端构建

```bash
cd web/buyer-h5 && npm ci && npm run build
cd web/merchant && npm ci && npm run build
cd web/admin && npm ci && npm run build
```

三端开发命令：`npm run dev`（端口分别为 5173 / 5174 / 5175），接口地址通过 `VITE_API_BASE_URL` 覆盖，默认 `http://localhost:8080`。

## 6. E2E 与压测

```bash
# 一键 E2E：自动启动临时 MySQL/Redis 与后端（随机端口），注入缩短后的超时配置，
# 执行 34 个主流程/异常/时间类/并发用例，结束后停止进程并删除临时库。
bash scripts/e2e/run-e2e.sh
# 等价于 check.sh e2e；本地工具链可用 TB_E2E_TOOLS_DIR 指定（默认自动发现仓库上级/根目录 .tools）。

# 对已有后端执行 E2E（需自行启动带缩短超时配置的服务，例如 --spring.profiles.active=local）：
export TB_E2E_BASE_URL=http://localhost:8080
export TB_ADMIN_PHONE=...
export TB_ADMIN_PASSWORD=...
export TB_PAYMENT_CALLBACK_SECRET=...
node scripts/e2e/run.mjs

node scripts/load/order-concurrency.mjs --base-url http://localhost:8080 --sku-id <id> --stock 10 --concurrency 100 --runs 3
node scripts/load/mixed-concurrency.mjs --base-url http://localhost:8080 --sku-id <id> --concurrency 20
```

E2E 每次生成唯一手机号/类目/店铺/商品/幂等键，可重复执行；输出不包含 token、密码、签名与完整手机号。
一键入口的临时数据库/Redis 与测试数据在退出时整体销毁；对已有后端执行时使用唯一测试数据、不清理历史数据。

## 7. 关键约定

- 统一响应 `{code,message,data}`；错误码 `40001/40100/40300/40400/40901/40902/50000`。
- 金额全链路整数分（JSON number）；ID/单号字符串；时间 ISO-8601 `+08:00`。
- 库存以 MySQL 条件更新（CAS）与流水唯一约束为唯一真相；Redis 仅缓存/任务单飞，不可用时降级。
- 真实支付/短信/生产部署不在本期范围（沙箱 + Mock）。
