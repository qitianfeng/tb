package com.tb.app.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.tb.TbApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 集成测试基类：启动完整 Spring Boot 应用（随机端口），连接真实 MySQL 8 与 Redis 7，
 * 通过 HTTP 验证模块间接口、数据库事务/约束与缓存交互。
 *
 * 数据库与 Redis 地址由环境变量提供（scripts/it/run-integration.sh 负责准备）：
 * TB_IT_DB_URL / TB_IT_DB_USER / TB_IT_DB_PASSWORD / TB_IT_REDIS_HOST / TB_IT_REDIS_PORT。
 */
@SpringBootTest(classes = TbApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AbstractIntegrationIT {
    protected static final String DB_URL = env("TB_IT_DB_URL",
            "jdbc:mysql://127.0.0.1:3307/tb_it?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true");
    protected static final String DB_USER = env("TB_IT_DB_USER", "tb");
    protected static final String DB_PASSWORD = envAllowEmpty("TB_IT_DB_PASSWORD", "tb_it_pass");
    protected static final String REDIS_HOST = env("TB_IT_REDIS_HOST", "127.0.0.1");
    protected static final int REDIS_PORT = Integer.parseInt(env("TB_IT_REDIS_PORT", "6380"));

    protected static final String JWT_SECRET = "it-jwt-secret-0123456789abcdef0123456789";
    protected static final String CALLBACK_SECRET = "it-callback-secret-0123456789abcdef";
    protected static final String ADMIN_PHONE = "13900000001";
    protected static final String ADMIN_PASSWORD = "Admin12345";
    protected static final String PASSWORD = "Abc12345";

    protected static final ObjectMapper MAPPER = new ObjectMapper();
    protected static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    @Qualifier("notificationExecutor")
    protected Executor notificationExecutor;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        ensureDatabase();
        registry.add("spring.datasource.url", () -> DB_URL);
        registry.add("spring.datasource.username", () -> DB_USER);
        registry.add("spring.datasource.password", () -> DB_PASSWORD);
        registry.add("spring.data.redis.host", () -> REDIS_HOST);
        registry.add("spring.data.redis.port", () -> REDIS_PORT);
        registry.add("tb.security.jwt-secret", () -> JWT_SECRET);
        registry.add("tb.payment.callback-secret", () -> CALLBACK_SECRET);
        registry.add("tb.admin.phone", () -> ADMIN_PHONE);
        registry.add("tb.admin.password", () -> ADMIN_PASSWORD);
        // 集成测试期间关闭定时任务的高频触发，由用例显式调用任务入口验证。
        registry.add("tb.trade.payment-timeout", () -> "30m");
        registry.add("tb.trade.timeout-close-interval", () -> "PT1H");
        registry.add("tb.trade.auto-confirm-interval", () -> "PT1H");
        registry.add("tb.trade.auto-confirm-days", () -> "10d");
        registry.add("tb.refund.merchant-deadline", () -> "48h");
        registry.add("tb.refund.arbitration-interval", () -> "PT1H");
        registry.add("tb.inventory.reconcile-enabled", () -> "false");
        registry.add("tb.logistics.speed-factor", () -> "1440");
    }

    @BeforeEach
    void cleanBefore() {
        cleanData();
    }

    @AfterEach
    void cleanAfter() {
        cleanData();
    }

    protected static String env(String name, String fallback) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) v = System.getProperty(name);
        return (v == null || v.isBlank()) ? fallback : v;
    }

    protected static String envAllowEmpty(String name, String fallback) {
        String v = System.getenv(name);
        if (v == null) v = System.getProperty(name);
        return v == null ? fallback : v;
    }

    /** 首次连接失败时尝试在 MySQL 服务上创建测试库（本地临时实例以 root 免密启动）。 */
    private static void ensureDatabase() {
        try (Connection ignored = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD)) {
            return;
        } catch (SQLException ignored) {
            // 继续尝试建库
        }
        String noQuery = DB_URL.contains("?") ? DB_URL.substring(0, DB_URL.indexOf('?')) : DB_URL;
        int slash = noQuery.lastIndexOf('/');
        String dbName = noQuery.substring(slash + 1).replace("`", "");
        String serverUrl = noQuery.substring(0, slash + 1)
                + (DB_URL.contains("?") ? DB_URL.substring(DB_URL.indexOf('?')) : "");
        try (Connection c = DriverManager.getConnection(serverUrl, DB_USER, DB_PASSWORD);
             Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE IF NOT EXISTS `" + dbName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        } catch (SQLException e) {
            throw new IllegalStateException("无法连接或创建集成测试数据库: " + DB_URL, e);
        }
    }

    /** 清理本用例产生的业务数据；保留平台管理员种子账号，并清理 Redis 缓存/任务锁。 */
    protected void cleanData() {
        awaitNotifications();
        List<String> tables = List.of(
                "address", "order_item", "order_status_log", "orders", "cart_item", "idempotency_record",
                "stock_flow", "sku_spec", "sku", "spu_attribute_value", "spu",
                "category_attribute_option", "category_attribute", "category",
                "payment_notify_log", "payment", "refund", "logistics",
                "message", "sms_send_log", "audit_log", "shop_audit_log", "shop");
        for (String table : tables) {
            jdbc.update("DELETE FROM `" + table + "`");
        }
        Long adminId = adminId();
        if (adminId == null) {
            jdbc.update("DELETE FROM `user_role`");
            jdbc.update("DELETE FROM `user`");
        } else {
            jdbc.update("DELETE FROM `user_role` WHERE user_id <> ?", adminId);
            jdbc.update("DELETE FROM `user` WHERE id <> ?", adminId);
        }
        try {
            redis.delete(List.of("tb:category:tree", "job:lock:OrderTimeoutCloseJob",
                    "job:lock:AutoConfirmJob", "job:lock:RefundArbitrationJob"));
        } catch (Exception ignored) {
            // Redis 清理失败由具体用例暴露
        }
    }

    protected Long adminId() {
        List<Long> ids = jdbc.queryForList("SELECT id FROM `user` WHERE phone = ?", Long.class, ADMIN_PHONE);
        return ids.isEmpty() ? null : ids.get(0);
    }

    protected void awaitNotifications() {
        if (!(notificationExecutor instanceof ThreadPoolTaskExecutor tpe)) return;
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            ThreadPoolExecutor pool = tpe.getThreadPoolExecutor();
            if (pool.getActiveCount() == 0 && pool.getQueue().isEmpty()) return;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    protected void awaitCount(String sql, long expected, Object... args) {
        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        long last = -1;
        while (System.nanoTime() < deadline) {
            last = jdbc.queryForObject(sql, Long.class, args);
            if (last >= expected) return;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        assertEquals(expected, last, "等待数据库条件超时: " + sql);
    }

    protected record HttpResult(int status, JsonNode json, String raw, String traceId) {
        public int code() {
            return json == null ? -1 : json.path("code").asInt(-1);
        }

        public JsonNode data() {
            return json == null ? null : json.path("data");
        }

        public String message() {
            return json == null ? null : json.path("message").asText();
        }
    }

    protected HttpResult call(String method, String path, String token, Object body, Map<String, String> headers) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(30));
            if (token != null) builder.header("Authorization", "Bearer " + token);
            if (headers != null) headers.forEach(builder::header);
            String payload = null;
            if (body != null) {
                payload = body instanceof String s ? s : MAPPER.writeValueAsString(body);
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode json = response.body() == null || response.body().isBlank() ? null : MAPPER.readTree(response.body());
            return new HttpResult(response.statusCode(), json, response.body(),
                    response.headers().firstValue("X-Trace-Id").orElse(null));
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path + " 调用失败", e);
        }
    }

    protected JsonNode ok(HttpResult result) {
        assertEquals(200, result.status(), "期望 HTTP 200，实际 " + result.status() + " body=" + result.raw());
        assertEquals(0, result.code(), "期望 code=0，实际 " + result.raw());
        return result.data();
    }

    protected HttpResult expectError(String method, String path, String token, Object body,
                                     Map<String, String> headers, int expectedHttp, int expectedCode) {
        HttpResult result = call(method, path, token, body, headers);
        assertEquals(expectedHttp, result.status(), "HTTP 状态不符: " + result.raw());
        assertEquals(expectedCode, result.code(), "错误码不符: " + result.raw());
        return result;
    }

    protected Account login(String phone, String password) {
        JsonNode data = ok(call("POST", "/api/auth/login", null,
                Map.of("phone", phone, "password", password), Map.of()));
        return new Account(phone, data.path("token").asText(), Long.parseLong(data.path("user").path("id").asText()));
    }

    protected Account admin() {
        return login(ADMIN_PHONE, ADMIN_PASSWORD);
    }

    protected Account registerAndLogin(String phone, String nickname) {
        JsonNode registered = ok(call("POST", "/api/auth/register", null,
                Map.of("phone", phone, "password", PASSWORD, "nickname", nickname), Map.of()));
        assertTrue(registered.path("userId").asText().length() > 0);
        return login(phone, PASSWORD);
    }

    protected long createLeafCategory(Account admin, String namePrefix) {
        String code = "c" + System.nanoTime();
        JsonNode root = ok(call("POST", "/api/admin/categories", admin.token(),
                Map.of("code", code + "r", "name", namePrefix + "根"), Map.of()));
        long rootId = Long.parseLong(root.path("id").asText());
        JsonNode child = ok(call("POST", "/api/admin/categories", admin.token(),
                Map.of("parentId", Long.toString(rootId), "code", code + "c", "name", "子类"), Map.of()));
        long childId = Long.parseLong(child.path("id").asText());
        JsonNode leaf = ok(call("POST", "/api/admin/categories", admin.token(),
                Map.of("parentId", Long.toString(childId), "code", code + "l", "name", "叶子"), Map.of()));
        assertEquals(3, leaf.path("level").asInt());
        return Long.parseLong(leaf.path("id").asText());
    }

    protected ShopFixture createActiveShop(Account merchant, Account admin, long leafCategoryId,
                                           String shopName, long shippingFee) {
        JsonNode applied = ok(call("POST", "/api/merchant/shops", merchant.token(),
                Map.of("shopName", shopName, "mainCategoryId", Long.toString(leafCategoryId),
                        "contactName", "张三", "contactPhone", merchant.phone()), Map.of()));
        assertEquals("PENDING_REVIEW", applied.path("status").asText());
        long shopId = Long.parseLong(applied.path("shopId").asText());
        JsonNode audited = ok(call("POST", "/api/admin/shops/" + shopId + "/audit", admin.token(),
                Map.of("approved", true), Map.of()));
        assertEquals("ACTIVE", audited.path("status").asText());
        JsonNode shipped = ok(call("PUT", "/api/merchant/shops/mine/shipping", merchant.token(),
                Map.of("shippingFee", shippingFee), Map.of()));
        assertEquals(shippingFee, shipped.path("shippingFee").asLong());
        return new ShopFixture(shopId, shippingFee);
    }

    protected ProductFixture createSimpleProduct(Account merchant, long categoryId, String title,
                                                 long price, int stock) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", Long.toString(categoryId));
        req.put("title", title);
        req.put("images", List.of("https://example.com/a.jpg"));
        req.put("attributes", List.of());
        req.put("skus", List.of(Map.of("price", price, "stock", stock, "specs", List.of())));
        JsonNode created = ok(call("POST", "/api/merchant/products", merchant.token(), req, Map.of()));
        long spuId = Long.parseLong(created.path("spuId").asText());
        assertEquals("DRAFT", created.path("status").asText());
        JsonNode onSale = ok(call("POST", "/api/merchant/products/" + spuId + "/on-sale", merchant.token(), null, Map.of()));
        assertEquals("ON_SALE", onSale.path("status").asText());
        JsonNode detail = ok(call("GET", "/api/merchant/products/" + spuId, merchant.token(), null, Map.of()));
        long skuId = Long.parseLong(detail.path("skus").get(0).path("skuId").asText());
        return new ProductFixture(spuId, skuId, skuId);
    }

    protected Map<String, Object> address(String phone) {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("receiver", "张三");
        address.put("phone", phone);
        address.put("province", "浙江省");
        address.put("city", "杭州市");
        address.put("district", "西湖区");
        address.put("detail", "文三路 1 号");
        return address;
    }

    protected String buyNow(Account buyer, long skuId, int quantity, String idemKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "BUY_NOW");
        body.put("skuId", Long.toString(skuId));
        body.put("quantity", quantity);
        body.put("address", address(buyer.phone()));
        JsonNode data = ok(call("POST", "/api/orders", buyer.token(), body, Map.of("Idempotency-Key", idemKey)));
        return data.path("orders").get(0).path("orderNo").asText();
    }

    protected Map<String, Object> buyNowBody(Account buyer, long skuId, int quantity) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "BUY_NOW");
        body.put("skuId", Long.toString(skuId));
        body.put("quantity", quantity);
        body.put("address", address(buyer.phone()));
        return body;
    }

    protected PaymentFixture payOrder(Account buyer, String orderNo) {
        JsonNode payment = ok(call("POST", "/api/orders/" + orderNo + "/payments", buyer.token(), Map.of(), Map.of()));
        String paymentNo = payment.path("paymentNo").asText();
        assertEquals("INIT", payment.path("status").asText());
        JsonNode paid = ok(call("POST", "/api/payments/" + paymentNo + "/sandbox/pay", buyer.token(),
                Map.of("result", "SUCCESS"), Map.of()));
        assertEquals("SUCCESS", paid.path("paymentStatus").asText());
        assertEquals("PAID", paid.path("orderStatus").asText());
        return new PaymentFixture(paymentNo, payment.path("amount").asLong());
    }

    protected record Account(String phone, String token, long userId) {}
    protected record ShopFixture(long shopId, long shippingFee) {}
    protected record ProductFixture(long spuId, long skuS, long skuM) {}
    protected record PaymentFixture(String paymentNo, long amount) {}
}
