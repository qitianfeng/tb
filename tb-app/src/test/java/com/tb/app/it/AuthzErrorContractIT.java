package com.tb.app.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-INT-014~016：鉴权/错误码契约、回调验签与错误记录、类目树 Redis 缓存与失效。
 */
class AuthzErrorContractIT extends AbstractIntegrationIT {

    @Test
    void authzErrorCodesAndTraceIdContract() {
        expectError("GET", "/api/orders", null, null, Map.of(), 401, 40100);
        expectError("POST", "/api/auth/register", null,
                Map.of("phone", "123", "password", "x", "nickname", ""), Map.of(), 400, 40001);
        expectError("GET", "/api/products/999999999", null, null, Map.of(), 404, 40400);

        Account admin = admin();
        Account merchant = registerAndLogin("13900000131", "契约商家");
        Account buyer = registerAndLogin("13900000132", "契约买家");
        expectError("GET", "/api/admin/dashboard/summary", buyer.token(), null, Map.of(), 403, 40300);
        expectError("GET", "/api/merchant/products", buyer.token(), null, Map.of(), 403, 40300);

        long leaf = createLeafCategory(admin, "契约");
        createActiveShop(merchant, admin, leaf, "契约店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "契约商品" + (System.nanoTime() % 100000), 1000, 2);
        expectError("POST", "/api/cart", buyer.token(),
                Map.of("skuId", Long.toString(product.skuS()), "quantity", 3), Map.of(), 409, 40901);

        String orderNo = buyNow(buyer, product.skuS(), 1, "it-contract-" + System.nanoTime());
        expectError("POST", "/api/orders/" + orderNo + "/confirm", buyer.token(), null, Map.of(), 409, 40902);

        // 回调验签失败记录 BAD_SIGN，且不泄露内部细节
        HttpResult badSign = expectError("POST", "/api/payments/notify", null,
                Map.of("notifyId", "IT-BAD-SIGN-" + System.nanoTime(), "paymentNo", "1", "amount", 100, "result", "SUCCESS"),
                Map.of("X-Pay-Signature", "bad", "X-Pay-Timestamp", Long.toString(Instant.now().getEpochSecond())),
                403, 40300);
        assertFalse(badSign.raw().matches("(?s).*(Exception|java\\.|com\\.tb\\.|SQL|stack).*"),
                "错误响应不应包含堆栈/类名/SQL: " + badSign.raw());
        assertTrue(count("SELECT COUNT(*) FROM payment_notify_log WHERE verify_result = 'BAD_SIGN' AND process_result = 'FAILED'") >= 1);

        // 合法签名但金额不一致 → 40001 + BAD_AMOUNT 记录
        JsonNode payment = ok(call("POST", "/api/orders/" + orderNo + "/payments", buyer.token(), Map.of(), Map.of()));
        String paymentNo = payment.path("paymentNo").asText();
        long amount = payment.path("amount").asLong();
        String notifyId = "IT-BAD-AMOUNT-" + System.nanoTime();
        String ts = Long.toString(Instant.now().getEpochSecond());
        String wrongAmountSig = hmacHex(paymentNo + "|" + (amount + 1) + "|" + notifyId + "|" + ts);
        expectError("POST", "/api/payments/notify", null,
                Map.of("notifyId", notifyId, "paymentNo", paymentNo, "amount", amount + 1, "result", "SUCCESS"),
                Map.of("X-Pay-Signature", wrongAmountSig, "X-Pay-Timestamp", ts), 400, 40001);
        assertEquals(1L, count("SELECT COUNT(*) FROM payment_notify_log WHERE notify_id = ? AND verify_result = 'BAD_AMOUNT' AND process_result = 'FAILED'", notifyId));

        // 过期时间戳即使签名正确也拒绝
        String expiredTs = Long.toString(Instant.now().getEpochSecond() - 600);
        String expiredSig = hmacHex(paymentNo + "|" + amount + "|" + notifyId + "|" + expiredTs);
        expectError("POST", "/api/payments/notify", null,
                Map.of("notifyId", notifyId, "paymentNo", paymentNo, "amount", amount, "result", "SUCCESS"),
                Map.of("X-Pay-Signature", expiredSig, "X-Pay-Timestamp", expiredTs), 403, 40300);

        // traceId 透传与非法替换
        HttpResult traced = call("GET", "/api/categories/tree", null, null, Map.of("X-Trace-Id", "it-trace-auth-01"));
        assertEquals(200, traced.status());
        assertEquals("it-trace-auth-01", traced.traceId());
        HttpResult replaced = call("GET", "/api/categories/tree", null, null, Map.of("X-Trace-Id", "bad"));
        assertNotNull(replaced.traceId());
        assertNotEquals("bad", replaced.traceId());
        assertEquals(36, replaced.traceId().length());
    }

    @Test
    void merchantCanReadAttributeTemplateAndPathVariantsAreDenied() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000141", "模板商家");
        Account buyer = registerAndLogin("13900000142", "模板买家");
        long leaf = createLeafCategory(admin, "模板");
        ok(call("POST", "/api/admin/categories/" + leaf + "/attributes", admin.token(),
                Map.of("name", "尺码", "type", "SELECT", "required", true, "spec", true, "sort", 1,
                        "options", List.of(Map.of("value", "S", "sort", 1), Map.of("value", "M", "sort", 2))),
                Map.of()));

        expectError("GET", "/api/merchant/categories/" + leaf + "/attributes", null, null, Map.of(), 401, 40100);
        expectError("GET", "/api/merchant/categories/" + leaf + "/attributes", buyer.token(), null, Map.of(), 403, 40300);
        expectError("GET", "/api/merchant/categories/" + leaf + "/attributes", merchant.token(), null, Map.of(), 403, 40300);

        createActiveShop(merchant, admin, leaf, "模板店" + (System.nanoTime() % 100000), 0);
        JsonNode attrs = ok(call("GET", "/api/merchant/categories/" + leaf + "/attributes", merchant.token(), null, Map.of()));
        assertTrue(attrs.toString().contains("尺码"), "商家应能读取属性模板: " + attrs);
        ok(call("GET", "/api/admin/categories/" + leaf + "/attributes", admin.token(), null, Map.of()));

        expectError("GET", "/api/admin;x/shops", buyer.token(), null, Map.of(), 403, 40300);
        expectError("GET", "/api/admin%3Bx/shops", buyer.token(), null, Map.of(), 403, 40300);
        expectError("GET", "/api/merchant;x/orders", merchant.token(), null, Map.of(), 403, 40300);
        expectError("GET", "/api/admin;x/shops", null, null, Map.of(), 403, 40300);
    }

    @Test
    void auditRejectReasonWithSpecialCharactersIsStoredAsJson() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000151", "特殊字符商家");
        long leaf = createLeafCategory(admin, "特殊");
        JsonNode applied = ok(call("POST", "/api/merchant/shops", merchant.token(),
                Map.of("shopName", "特殊店" + (System.nanoTime() % 100000),
                        "mainCategoryId", Long.toString(leaf), "contactName", "张三",
                        "contactPhone", merchant.phone()), Map.of()));
        long shopId = Long.parseLong(applied.path("shopId").asText());
        String reason = "a\\b\nc\"d\t";
        ok(call("POST", "/api/admin/shops/" + shopId + "/audit", admin.token(),
                Map.of("approved", false, "reason", reason), Map.of()));
        assertEquals("REJECTED", jdbc.queryForObject("SELECT status FROM shop WHERE id = ?", String.class, shopId));
        String detail = jdbc.queryForObject(
                "SELECT detail FROM audit_log WHERE action = 'SHOP_AUDIT' AND object_id = ?",
                String.class, Long.toString(shopId));
        JsonNode detailNode = objectMapper.readTree(detail);
        assertEquals(reason.trim(), detailNode.path("reason").asText());
    }

    @Test
    void categoryTreeUsesRedisCacheAndInvalidatesOnWrite() {
        Account admin = admin();
        String codePrefix = "cache" + System.nanoTime();
        JsonNode root = ok(call("POST", "/api/admin/categories", admin.token(),
                Map.of("code", codePrefix + "r", "name", "缓存根"), Map.of()));
        long rootId = Long.parseLong(root.path("id").asText());
        assertNull(redis.opsForValue().get("tb:category:tree"), "写操作应清除类目树缓存");

        JsonNode tree = ok(call("GET", "/api/categories/tree", null, null, Map.of()));
        assertTrue(tree.toString().contains(codePrefix + "r"));
        String cached = redis.opsForValue().get("tb:category:tree");
        assertNotNull(cached, "首次读取类目树应写入 Redis 缓存");
        assertTrue(cached.contains(codePrefix + "r"));
        Long ttl = redis.getExpire("tb:category:tree", TimeUnit.SECONDS);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 300, "缓存 TTL 应在 5 分钟内: " + ttl);

        // 第二次读取命中缓存
        JsonNode treeAgain = ok(call("GET", "/api/categories/tree", null, null, Map.of()));
        assertEquals(tree.toString(), treeAgain.toString());

        // 新增类目后缓存失效并重建
        String childCode = codePrefix + "c";
        ok(call("POST", "/api/admin/categories", admin.token(),
                Map.of("parentId", Long.toString(rootId), "code", childCode, "name", "缓存子类"), Map.of()));
        assertNull(redis.opsForValue().get("tb:category:tree"), "新增类目应使缓存失效");
        JsonNode rebuilt = ok(call("GET", "/api/categories/tree", null, null, Map.of()));
        assertTrue(rebuilt.toString().contains(childCode));
        assertNotNull(redis.opsForValue().get("tb:category:tree"));

        // 停用后缓存失效，树中不再出现
        ok(call("POST", "/api/admin/categories/" + rootId + "/status", admin.token(),
                Map.of("enabled", false), Map.of()));
        assertNull(redis.opsForValue().get("tb:category:tree"), "停用类目应使缓存失效");
        JsonNode afterDisable = ok(call("GET", "/api/categories/tree", null, null, Map.of()));
        assertFalse(afterDisable.toString().contains(codePrefix + "r"));
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    private String hmacHex(String data) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(CALLBACK_SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] bytes = mac.doFinal(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
