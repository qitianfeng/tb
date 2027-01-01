package com.tb.app.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-INT-006~009：真实 MySQL 并发下的库存不超卖、幂等下单、支付回调幂等、退款同意幂等。
 */
class ConcurrencyIT extends AbstractIntegrationIT {

    @Test
    void concurrentOrdersDoNotOversell() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000051", "并发商家");
        Account buyer = registerAndLogin("13900000052", "并发买家");
        long leaf = createLeafCategory(admin, "并发");
        createActiveShop(merchant, admin, leaf, "并发店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "并发商品" + (System.nanoTime() % 100000), 1000, 10);

        int concurrency = 40;
        String prefix = "it-conc-" + System.nanoTime();
        List<HttpResult> results = concurrently(concurrency, i ->
                call("POST", "/api/orders", buyer.token(), buyNowBody(buyer, product.skuS(), 1),
                        Map.of("Idempotency-Key", prefix + "-" + i)));
        long success = results.stream().filter(r -> r.code() == 0).count();
        long shortage = results.stream().filter(r -> r.code() == 40901).count();
        long other = results.stream().filter(r -> r.code() != 0 && r.code() != 40901).count();
        assertEquals(10, success, "库存 10 时并发 40 单应仅成功 10 单");
        assertEquals(30, shortage, "其余应返回 40901 库存不足");
        assertEquals(0, other, "不应出现其他错误: " + results.stream().filter(r -> r.code() != 0 && r.code() != 40901)
                .map(HttpResult::raw).toList());

        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(10, ((Number) sku.get("stock")).intValue());
        assertEquals(10, ((Number) sku.get("locked")).intValue());
        assertEquals(0, ((Number) sku.get("sold")).intValue());
        assertTrue(((Number) sku.get("stock")).intValue() >= 0, "库存不得为负");
        assertEquals(10L, count("SELECT COUNT(*) FROM orders"));
        assertEquals(10L, count("SELECT COUNT(*) FROM stock_flow WHERE sku_id = ? AND change_type = 'RESERVE'", product.skuS()));
        assertEquals(10L, count("SELECT COALESCE(SUM(change_qty), 0) FROM stock_flow WHERE sku_id = ? AND change_type = 'RESERVE'",
                product.skuS()));
    }

    @Test
    void concurrentCartCheckoutWithDifferentKeysCreatesSingleOrder() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000091", "购物车并发商家");
        Account buyer = registerAndLogin("13900000092", "购物车并发买家");
        long leaf = createLeafCategory(admin, "购物车并发");
        createActiveShop(merchant, admin, leaf, "购物车并发店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "购物车并发商品" + (System.nanoTime() % 100000), 1000, 5);
        JsonNode added = ok(call("POST", "/api/cart", buyer.token(),
                Map.of("skuId", Long.toString(product.skuS()), "quantity", 1), Map.of()));
        String cartItemId = added.path("cartItemId").asText();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "CART");
        body.put("cartItemIds", List.of(cartItemId));
        body.put("address", address(buyer.phone()));
        String prefix = "it-cart-conc-" + System.nanoTime();
        List<HttpResult> results = concurrently(10, i ->
                call("POST", "/api/orders", buyer.token(), body, Map.of("Idempotency-Key", prefix + "-" + i)));
        long success = results.stream().filter(r -> r.code() == 0).count();
        long other = results.stream().filter(r -> r.code() != 0 && r.code() != 40400).count();
        assertEquals(1, success, "同一购物车条目并发结算仅应成功一次: " + results.stream().map(HttpResult::raw).toList());
        assertEquals(0, other, "失败方应返回 40400 而非 50000: " + results.stream()
                .filter(r -> r.code() != 0 && r.code() != 40400).map(HttpResult::raw).toList());
        assertEquals(1L, count("SELECT COUNT(*) FROM orders"));
        assertEquals(1, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, product.skuS()));
        assertEquals(0L, count("SELECT COUNT(*) FROM cart_item WHERE id = ?", Long.parseLong(cartItemId)));
    }

    @Test
    void concurrentSameIdempotencyKeyCreatesSingleOrder() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000061", "幂等商家");
        Account buyer = registerAndLogin("13900000062", "幂等买家");
        long leaf = createLeafCategory(admin, "幂等");
        createActiveShop(merchant, admin, leaf, "幂等店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "幂等商品" + (System.nanoTime() % 100000), 1000, 5);

        String idemKey = "it-same-key-" + System.nanoTime();
        List<HttpResult> results = concurrently(20, i ->
                call("POST", "/api/orders", buyer.token(), buyNowBody(buyer, product.skuS(), 1),
                        Map.of("Idempotency-Key", idemKey)));
        assertEquals(20, results.stream().filter(r -> r.code() == 0).count(),
                "同幂等键并发应全部返回成功快照: " + results.stream().map(HttpResult::raw).toList());
        long distinctOrders = results.stream()
                .map(r -> r.data().path("orders").get(0).path("orderNo").asText())
                .distinct().count();
        assertEquals(1, distinctOrders, "同幂等键应只生成一个订单号");
        assertEquals(1L, count("SELECT COUNT(*) FROM orders"));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE sku_id = ? AND change_type = 'RESERVE'", product.skuS()));
        assertEquals(1, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, product.skuS()));
        assertEquals(1L, count("SELECT COUNT(*) FROM idempotency_record WHERE idem_key = ? AND status = 'SUCCESS'", idemKey));
    }

    @Test
    void concurrentPaymentCallbacksAreIdempotent() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000071", "回调商家");
        Account buyer = registerAndLogin("13900000072", "回调买家");
        long leaf = createLeafCategory(admin, "回调");
        createActiveShop(merchant, admin, leaf, "回调店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "回调商品" + (System.nanoTime() % 100000), 1500, 5);
        String orderNo = buyNow(buyer, product.skuS(), 1, "it-cb-" + System.nanoTime());
        var payment = ok(call("POST", "/api/orders/" + orderNo + "/payments", buyer.token(), Map.of(), Map.of()));
        String paymentNo = payment.path("paymentNo").asText();
        long amount = payment.path("amount").asLong();

        String notifyId = "IT-NOTIFY-" + System.nanoTime();
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String signature = hmacHex(paymentNo + "|" + amount + "|" + notifyId + "|" + timestamp);
        Map<String, Object> body = Map.of("notifyId", notifyId, "paymentNo", paymentNo,
                "amount", amount, "result", "SUCCESS");
        Map<String, String> headers = Map.of("X-Pay-Signature", signature, "X-Pay-Timestamp", timestamp);

        List<HttpResult> results = concurrently(20, i ->
                call("POST", "/api/payments/notify", null, body, headers));
        assertEquals(20, results.stream().filter(r -> r.code() == 0).count(),
                "重复回调应幂等返回成功: " + results.stream().map(HttpResult::raw).toList());
        assertEquals("SUCCESS", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, paymentNo));
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM payment_notify_log WHERE notify_id = ? AND verify_result = 'OK' AND process_result = 'OK'",
                notifyId));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'PAY_SUCCESS'", orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'SALE'",
                paymentNo, product.skuS()));
        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(0, ((Number) sku.get("locked")).intValue());
        assertEquals(1, ((Number) sku.get("sold")).intValue());
    }

    @Test
    void concurrentMerchantAgreeRefundsOnce() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000081", "退款商家");
        Account buyer = registerAndLogin("13900000082", "退款买家");
        long leaf = createLeafCategory(admin, "退款并发");
        createActiveShop(merchant, admin, leaf, "退款并发店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "退款并发商品" + (System.nanoTime() % 100000), 1200, 5);
        String orderNo = buyNow(buyer, product.skuS(), 2, "it-refund-conc-" + System.nanoTime());
        payOrder(buyer, orderNo);
        String refundNo = ok(call("POST", "/api/orders/" + orderNo + "/refunds", buyer.token(),
                Map.of("reason", "并发退款"), Map.of())).path("refundNo").asText();

        List<HttpResult> results = concurrently(10, i ->
                call("POST", "/api/merchant/refunds/" + refundNo + "/agree", merchant.token(), null, Map.of()));
        long success = results.stream().filter(r -> r.code() == 0).count();
        long conflict = results.stream().filter(r -> r.code() == 40902).count();
        assertEquals(1, success, "并发同意退款只应成功一次: " + results.stream().map(HttpResult::raw).toList());
        assertEquals(9, conflict, "其余应返回 40902 状态冲突");
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM refund WHERE refund_no = ?", String.class, refundNo));
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RESTOCK'",
                refundNo, product.skuS()));
        assertEquals(1L, count("SELECT COUNT(*) FROM audit_log WHERE action = 'REFUND_AGREE' AND object_id = ?", refundNo));
        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(0, ((Number) sku.get("sold")).intValue());
    }

    private List<HttpResult> concurrently(int n, IntFunction<HttpResult> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return task.apply(idx);
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            List<HttpResult> results = new ArrayList<>();
            for (Future<HttpResult> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private String hmacHex(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(CALLBACK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] bytes = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }
}
