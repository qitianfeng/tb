package com.tb.app.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-INT-002~005：交易主流程、按店铺拆单、退款拒绝、站内信/审计/看板，
 * 覆盖 Controller → Service → JPA/MySQL → Redis → 通知/审计端口 的完整链路。
 */
class TradeFlowIT extends AbstractIntegrationIT {

    @Test
    void fullTradeFlowEndToEnd() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000011", "商家甲");
        Account buyer = registerAndLogin("13900000012", "买家乙");
        long leaf = createLeafCategory(admin, "服饰");

        JsonNode material = ok(call("POST", "/api/admin/categories/" + leaf + "/attributes", admin.token(),
                Map.of("name", "材质", "type", "SELECT", "required", true, "spec", false, "sort", 1,
                        "options", List.of(Map.of("value", "棉", "sort", 1), Map.of("value", "涤纶", "sort", 2))),
                Map.of()));
        long materialId = Long.parseLong(material.path("id").asText());
        JsonNode size = ok(call("POST", "/api/admin/categories/" + leaf + "/attributes", admin.token(),
                Map.of("name", "尺码", "type", "SELECT", "required", false, "spec", true, "sort", 2,
                        "options", List.of(Map.of("value", "S", "sort", 1), Map.of("value", "M", "sort", 2))),
                Map.of()));
        long sizeId = Long.parseLong(size.path("id").asText());

        ShopFixture shop = createActiveShop(merchant, admin, leaf, "集成测试店" + (System.nanoTime() % 100000), 800);
        JsonNode me = ok(call("GET", "/api/auth/me", merchant.token(), null, Map.of()));
        assertTrue(me.path("roles").toString().contains("MERCHANT"), "审核通过后应授予 MERCHANT 角色");

        String title = "集成连衣裙" + (System.nanoTime() % 100000);
        Map<String, Object> productReq = new LinkedHashMap<>();
        productReq.put("categoryId", Long.toString(leaf));
        productReq.put("title", title);
        productReq.put("images", List.of("https://example.com/a.jpg"));
        productReq.put("attributes", List.of(Map.of("attributeId", Long.toString(materialId), "value", "棉")));
        productReq.put("skus", List.of(
                Map.of("price", 1999, "stock", 10,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "S"))),
                Map.of("price", 2099, "stock", 5,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "M")))));
        JsonNode created = ok(call("POST", "/api/merchant/products", merchant.token(), productReq, Map.of()));
        long spuId = Long.parseLong(created.path("spuId").asText());
        assertEquals("DRAFT", created.path("status").asText());
        JsonNode onSale = ok(call("POST", "/api/merchant/products/" + spuId + "/on-sale", merchant.token(), null, Map.of()));
        assertEquals("ON_SALE", onSale.path("status").asText());
        JsonNode merchantDetail = ok(call("GET", "/api/merchant/products/" + spuId, merchant.token(), null, Map.of()));
        assertEquals(2, merchantDetail.path("skus").size());
        long skuS = skuIdBySpec(merchantDetail, "S");
        long skuM = skuIdBySpec(merchantDetail, "M");

        JsonNode found = ok(call("GET", "/api/products/search?keyword="
                + URLEncoder.encode(title, StandardCharsets.UTF_8) + "&page=1&size=20", null, null, Map.of()));
        assertTrue(found.path("list").toString().contains(Long.toString(spuId)), "搜索应命中新上架商品");
        JsonNode detail = ok(call("GET", "/api/products/" + spuId, null, null, Map.of()));
        assertEquals(2, detail.path("skus").size());
        assertEquals(10, skuNode(detail, skuS).path("availableStock").asInt());
        JsonNode bySpec = ok(call("GET", "/api/products/" + spuId + "/skus?specs="
                + URLEncoder.encode("尺码:S", StandardCharsets.UTF_8), null, null, Map.of()));
        assertEquals(skuS, Long.parseLong(bySpec.path("skuId").asText()));

        JsonNode added = ok(call("POST", "/api/cart", buyer.token(),
                Map.of("skuId", Long.toString(skuS), "quantity", 1), Map.of()));
        String cartItemId = added.path("cartItemId").asText();
        String idemKey = "it-flow-" + System.nanoTime();
        Map<String, Object> orderBody = new LinkedHashMap<>();
        orderBody.put("source", "CART");
        orderBody.put("cartItemIds", List.of(cartItemId));
        orderBody.put("address", address(buyer.phone()));
        JsonNode orderData = ok(call("POST", "/api/orders", buyer.token(), orderBody,
                Map.of("Idempotency-Key", idemKey)));
        JsonNode orderView = orderData.path("orders").get(0);
        String orderNo = orderView.path("orderNo").asText();
        assertEquals(1999, orderView.path("itemAmount").asLong());
        assertEquals(800, orderView.path("shippingFee").asLong());
        assertEquals(2799, orderView.path("payAmount").asLong());
        assertEquals("PENDING_PAYMENT", orderView.path("status").asText());
        assertEquals(shop.shopId(), Long.parseLong(orderView.path("shopId").asText()));

        Map<String, Object> skuRow = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", skuS);
        assertEquals(10, ((Number) skuRow.get("stock")).intValue());
        assertEquals(1, ((Number) skuRow.get("locked")).intValue());
        assertEquals(0, ((Number) skuRow.get("sold")).intValue());
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RESERVE'",
                orderNo, skuS));
        assertEquals(1L, count("SELECT COUNT(*) FROM orders WHERE order_no = ?", orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_item WHERE order_no = ?", orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM address WHERE order_no = ?", orderNo));

        // 幂等重放：返回同一订单，不重复预占
        JsonNode replay = ok(call("POST", "/api/orders", buyer.token(), orderBody,
                Map.of("Idempotency-Key", idemKey)));
        assertEquals(orderNo, replay.path("orders").get(0).path("orderNo").asText());
        assertEquals(1L, count("SELECT COUNT(*) FROM orders WHERE order_no = ?", orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RESERVE'",
                orderNo, skuS));
        JsonNode cart = ok(call("GET", "/api/cart", buyer.token(), null, Map.of()));
        assertEquals(0, cart.path("items").size(), "下单后购物车条目应被清除");

        // 支付：创建支付单 + 沙箱支付（内部签名回调）
        PaymentFixture pay = payOrder(buyer, orderNo);
        assertEquals(2799, pay.amount());
        assertEquals("SUCCESS", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, pay.paymentNo()));
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        Map<String, Object> notifyRow = jdbc.queryForMap(
                "SELECT verify_result, process_result, attempts FROM payment_notify_log WHERE payment_no = ?", pay.paymentNo());
        assertEquals("OK", notifyRow.get("verify_result"));
        assertEquals("OK", notifyRow.get("process_result"));
        assertEquals(1, ((Number) notifyRow.get("attempts")).intValue());
        Map<String, Object> paidSku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", skuS);
        assertEquals(10, ((Number) paidSku.get("stock")).intValue());
        assertEquals(0, ((Number) paidSku.get("locked")).intValue());
        assertEquals(1, ((Number) paidSku.get("sold")).intValue());
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'SALE'",
                pay.paymentNo(), skuS));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'PAY_SUCCESS'", orderNo));
        JsonNode paidDetail = ok(call("GET", "/api/products/" + spuId, null, null, Map.of()));
        assertEquals(9, skuNode(paidDetail, skuS).path("availableStock").asInt());

        // 发货 + 物流轨迹
        String trackingNo = "SF" + System.nanoTime();
        JsonNode shipped = ok(call("POST", "/api/merchant/orders/" + orderNo + "/ship", merchant.token(),
                Map.of("logisticsCompany", "SF", "trackingNo", trackingNo), Map.of()));
        assertEquals("SHIPPED", shipped.path("status").asText());
        JsonNode logistics = ok(call("GET", "/api/orders/" + orderNo + "/logistics", buyer.token(), null, Map.of()));
        assertEquals("SF", logistics.path("company").asText());
        assertEquals(trackingNo, logistics.path("trackingNo").asText());
        assertTrue(logistics.path("nodes").size() >= 1, "应返回至少一个物流节点");
        assertEquals(1L, count("SELECT COUNT(*) FROM logistics WHERE order_no = ? AND tracking_no = ?", orderNo, trackingNo));

        // 确认收货
        JsonNode confirmed = ok(call("POST", "/api/orders/" + orderNo + "/confirm", buyer.token(), null, Map.of()));
        assertEquals("COMPLETED", confirmed.path("status").asText());
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertNotNull(jdbc.queryForObject("SELECT completed_at FROM orders WHERE order_no = ?", java.sql.Timestamp.class, orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'CONFIRM_RECEIPT'", orderNo));

        // 仅退款：申请 → 商家同意 → REFUNDED + 库存回补
        JsonNode applied = ok(call("POST", "/api/orders/" + orderNo + "/refunds", buyer.token(),
                Map.of("reason", "不想要了"), Map.of()));
        String refundNo = applied.path("refundNo").asText();
        assertEquals("PENDING_MERCHANT", applied.path("status").asText());
        assertEquals("REFUNDING", applied.path("orderStatus").asText());
        assertEquals(2799, applied.path("amount").asLong());
        assertEquals("REFUNDING", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals("PENDING_MERCHANT", jdbc.queryForObject("SELECT status FROM refund WHERE refund_no = ?", String.class, refundNo));

        JsonNode agreed = ok(call("POST", "/api/merchant/refunds/" + refundNo + "/agree", merchant.token(), null, Map.of()));
        assertEquals("REFUNDED", agreed.path("status").asText());
        assertEquals("REFUNDED", agreed.path("orderStatus").asText());
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        Map<String, Object> refundRow = jdbc.queryForMap(
                "SELECT status, restock_required, refunded_at, active_key FROM refund WHERE refund_no = ?", refundNo);
        assertEquals("REFUNDED", refundRow.get("status"));
        assertNotNull(refundRow.get("refunded_at"));
        assertNull(refundRow.get("active_key"));
        Map<String, Object> refundedSku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", skuS);
        assertEquals(10, ((Number) refundedSku.get("stock")).intValue());
        assertEquals(0, ((Number) refundedSku.get("locked")).intValue());
        assertEquals(0, ((Number) refundedSku.get("sold")).intValue());
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RESTOCK'",
                refundNo, skuS));
        JsonNode refundedDetail = ok(call("GET", "/api/products/" + spuId, null, null, Map.of()));
        assertEquals(10, skuNode(refundedDetail, skuS).path("availableStock").asInt());
        assertEquals(1L, count("SELECT COUNT(*) FROM audit_log WHERE action = 'REFUND_AGREE' AND object_id = ? AND result = 'APPROVED'", refundNo));

        // 通知：站内信 + 短信 Mock 均落库，且手机号脱敏
        for (String type : List.of("ORDER_CREATED", "PAYMENT_SUCCEEDED", "ORDER_SHIPPED", "ORDER_COMPLETED", "REFUND_AGREED")) {
            awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = ?", 1, buyer.userId(), type);
        }
        awaitCount("SELECT COUNT(*) FROM sms_send_log WHERE biz_no = ? AND template_code = 'REFUND_AGREED' AND status = 'SENT'",
                1, refundNo);
        String masked = jdbc.queryForObject(
                "SELECT phone_masked FROM sms_send_log WHERE biz_no = ? AND template_code = 'REFUND_AGREED'", String.class, refundNo);
        assertFalse(masked.contains(buyer.phone()), "短信日志不得保存完整手机号");
        assertTrue(masked.contains("*"), "手机号应脱敏");

        // 统一响应结构与 traceId 透传
        HttpResult traced = call("GET", "/api/products/" + spuId, null, null, Map.of("X-Trace-Id", "it-trace-0001"));
        assertEquals(200, traced.status());
        assertEquals(0, traced.code());
        assertEquals("it-trace-0001", traced.traceId());
        assertTrue(traced.json().has("code") && traced.json().has("message") && traced.json().has("data"));
    }

    @Test
    void cartOrderSplitsByShopWithFixedShipping() {
        Account admin = admin();
        Account merchantA = registerAndLogin("13900000021", "商家A");
        Account merchantB = registerAndLogin("13900000022", "商家B");
        Account buyer = registerAndLogin("13900000023", "买家C");
        long leaf = createLeafCategory(admin, "拆单");
        ShopFixture shopA = createActiveShop(merchantA, admin, leaf, "拆单店A" + (System.nanoTime() % 100000), 500);
        ShopFixture shopB = createActiveShop(merchantB, admin, leaf, "拆单店B" + (System.nanoTime() % 100000), 800);
        ProductFixture productA = createSimpleProduct(merchantA, leaf, "商品A" + (System.nanoTime() % 100000), 1000, 5);
        ProductFixture productB = createSimpleProduct(merchantB, leaf, "商品B" + (System.nanoTime() % 100000), 2000, 5);

        String cartA = ok(call("POST", "/api/cart", buyer.token(),
                Map.of("skuId", Long.toString(productA.skuS()), "quantity", 1), Map.of())).path("cartItemId").asText();
        String cartB = ok(call("POST", "/api/cart", buyer.token(),
                Map.of("skuId", Long.toString(productB.skuS()), "quantity", 2), Map.of())).path("cartItemId").asText();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "CART");
        body.put("cartItemIds", List.of(cartA, cartB));
        body.put("address", address(buyer.phone()));
        JsonNode data = ok(call("POST", "/api/orders", buyer.token(), body,
                Map.of("Idempotency-Key", "it-split-" + System.nanoTime())));
        assertEquals(2, data.path("orders").size(), "应按店铺拆成 2 个订单");
        Map<String, JsonNode> byShop = new LinkedHashMap<>();
        for (JsonNode o : data.path("orders")) byShop.put(o.path("shopId").asText(), o);
        JsonNode orderA = byShop.get(Long.toString(shopA.shopId()));
        JsonNode orderB = byShop.get(Long.toString(shopB.shopId()));
        assertNotNull(orderA);
        assertNotNull(orderB);
        assertEquals(1000, orderA.path("itemAmount").asLong());
        assertEquals(500, orderA.path("shippingFee").asLong());
        assertEquals(1500, orderA.path("payAmount").asLong());
        assertEquals(4000, orderB.path("itemAmount").asLong());
        assertEquals(800, orderB.path("shippingFee").asLong());
        assertEquals(4800, orderB.path("payAmount").asLong());
        assertEquals(2L, count("SELECT COUNT(*) FROM orders"));
        assertEquals(2L, count("SELECT COUNT(*) FROM order_item"));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND change_type = 'RESERVE'",
                orderA.path("orderNo").asText()));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND change_type = 'RESERVE'",
                orderB.path("orderNo").asText()));
        assertEquals(0L, count("SELECT COUNT(*) FROM cart_item"));
        assertEquals(1, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, productA.skuS()));
        assertEquals(2, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, productB.skuS()));
    }

    @Test
    void merchantRejectRestoresPaidStatusWithoutRestock() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000031", "商家D");
        Account buyer = registerAndLogin("13900000032", "买家E");
        long leaf = createLeafCategory(admin, "拒绝");
        createActiveShop(merchant, admin, leaf, "拒绝店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "拒绝商品" + (System.nanoTime() % 100000), 1200, 5);
        String orderNo = buyNow(buyer, product.skuS(), 2, "it-reject-" + System.nanoTime());
        payOrder(buyer, orderNo);
        assertEquals(2, jdbc.queryForObject("SELECT sold FROM sku WHERE id = ?", Integer.class, product.skuS()));

        String refundNo = ok(call("POST", "/api/orders/" + orderNo + "/refunds", buyer.token(),
                Map.of("reason", "尺寸不合适"), Map.of())).path("refundNo").asText();
        JsonNode rejected = ok(call("POST", "/api/merchant/refunds/" + refundNo + "/reject", merchant.token(),
                Map.of("reason", "不符合退款条件"), Map.of()));
        assertEquals("REJECTED", rejected.path("status").asText());
        assertEquals("PAID", rejected.path("orderStatus").asText());
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, reject_reason, active_key FROM refund WHERE refund_no = ?", refundNo);
        assertEquals("REJECTED", row.get("status"));
        assertEquals("不符合退款条件", row.get("reject_reason"));
        assertNull(row.get("active_key"));
        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(2, ((Number) sku.get("sold")).intValue(), "拒绝退款不应回补库存");
        assertEquals(0L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND change_type = 'RESTOCK'", refundNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM audit_log WHERE action = 'REFUND_REJECT' AND object_id = ? AND result = 'REJECTED'", refundNo));
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'REFUND_REJECTED'", 1, buyer.userId());

        // 拒绝后可再次申请（active_key 已释放）
        JsonNode reapply = ok(call("POST", "/api/orders/" + orderNo + "/refunds", buyer.token(),
                Map.of("reason", "再次申请"), Map.of()));
        assertEquals("PENDING_MERCHANT", reapply.path("status").asText());
    }

    @Test
    void messagesAuditAndDashboardEndpoints() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000041", "商家F");
        Account buyer = registerAndLogin("13900000042", "买家G");
        Account other = registerAndLogin("13900000043", "其他H");
        long leaf = createLeafCategory(admin, "消息");
        createActiveShop(merchant, admin, leaf, "消息店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "消息商品" + (System.nanoTime() % 100000), 900, 3);
        String orderNo = buyNow(buyer, product.skuS(), 1, "it-msg-" + System.nanoTime());
        payOrder(buyer, orderNo);
        ok(call("POST", "/api/merchant/orders/" + orderNo + "/ship", merchant.token(),
                Map.of("logisticsCompany", "YT", "trackingNo", "YT" + System.nanoTime()), Map.of()));
        for (String type : List.of("ORDER_CREATED", "PAYMENT_SUCCEEDED", "ORDER_SHIPPED")) {
            awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = ?", 1, buyer.userId(), type);
        }

        JsonNode page = ok(call("GET", "/api/messages?page=1&size=20", buyer.token(), null, Map.of()));
        assertTrue(page.path("total").asLong() >= 3);
        JsonNode first = page.path("list").get(0);
        String messageId = first.path("id").asText();
        assertEquals(false, first.path("read").asBoolean());
        JsonNode unreadBefore = ok(call("GET", "/api/messages/unread-count", buyer.token(), null, Map.of()));
        long before = unreadBefore.path("count").asLong();
        assertTrue(before >= 3);

        expectError("POST", "/api/messages/" + messageId + "/read", other.token(), null, Map.of(), 403, 40300);
        ok(call("POST", "/api/messages/" + messageId + "/read", buyer.token(), null, Map.of()));
        JsonNode unreadAfter = ok(call("GET", "/api/messages/unread-count", buyer.token(), null, Map.of()));
        assertEquals(before - 1, unreadAfter.path("count").asLong());
        ok(call("POST", "/api/messages/" + messageId + "/read", buyer.token(), null, Map.of()));
        assertEquals(before - 1, ok(call("GET", "/api/messages/unread-count", buyer.token(), null, Map.of())).path("count").asLong());

        JsonNode audit = ok(call("GET", "/api/admin/audit-logs?page=1&size=20", admin.token(), null, Map.of()));
        assertTrue(audit.path("total").asLong() >= 3);
        JsonNode shopAudit = ok(call("GET", "/api/admin/audit-logs?action=SHOP_AUDIT&page=1&size=20", admin.token(), null, Map.of()));
        assertTrue(shopAudit.path("total").asLong() >= 1);

        JsonNode dashboard = ok(call("GET", "/api/admin/dashboard/summary", admin.token(), null, Map.of()));
        List<String> keys = new ArrayList<>();
        dashboard.fieldNames().forEachRemaining(keys::add);
        assertTrue(keys.size() >= 4, "看板应返回 4 项指标: " + keys);
    }

    @Test
    void editingProductSwapsSkuSpecsWithoutConflict() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000161", "交换商家");
        long leaf = createLeafCategory(admin, "交换");
        JsonNode size = ok(call("POST", "/api/admin/categories/" + leaf + "/attributes", admin.token(),
                Map.of("name", "尺码", "type", "SELECT", "required", false, "spec", true, "sort", 1,
                        "options", List.of(Map.of("value", "S", "sort", 1), Map.of("value", "M", "sort", 2))),
                Map.of()));
        long sizeId = Long.parseLong(size.path("id").asText());
        createActiveShop(merchant, admin, leaf, "交换店" + (System.nanoTime() % 100000), 0);

        Map<String, Object> createReq = new LinkedHashMap<>();
        createReq.put("categoryId", Long.toString(leaf));
        createReq.put("title", "交换商品" + (System.nanoTime() % 100000));
        createReq.put("images", List.of("https://example.com/a.jpg"));
        createReq.put("attributes", List.of());
        createReq.put("skus", List.of(
                Map.of("price", 1000, "stock", 5,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "S"))),
                Map.of("price", 1200, "stock", 5,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "M")))));
        JsonNode created = ok(call("POST", "/api/merchant/products", merchant.token(), createReq, Map.of()));
        long spuId = Long.parseLong(created.path("spuId").asText());
        JsonNode detail = ok(call("GET", "/api/merchant/products/" + spuId, merchant.token(), null, Map.of()));
        long skuS = skuIdBySpec(detail, "S");
        long skuM = skuIdBySpec(detail, "M");

        Map<String, Object> updateReq = new LinkedHashMap<>();
        updateReq.put("categoryId", Long.toString(leaf));
        updateReq.put("title", "交换商品" + (System.nanoTime() % 100000));
        updateReq.put("images", List.of("https://example.com/a.jpg"));
        updateReq.put("attributes", List.of());
        updateReq.put("skus", List.of(
                Map.of("skuId", Long.toString(skuS), "price", 1000, "stock", 5,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "M"))),
                Map.of("skuId", Long.toString(skuM), "price", 1200, "stock", 5,
                        "specs", List.of(Map.of("attributeId", Long.toString(sizeId), "value", "S")))));
        ok(call("PUT", "/api/merchant/products/" + spuId, merchant.token(), updateReq, Map.of()));
        JsonNode after = ok(call("GET", "/api/merchant/products/" + spuId, merchant.token(), null, Map.of()));
        assertEquals("M", skuNode(after, skuS).path("specs").get(0).path("value").asText());
        assertEquals("S", skuNode(after, skuM).path("specs").get(0).path("value").asText());
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    private long skuIdBySpec(JsonNode productDetail, String specValue) {
        for (JsonNode sku : productDetail.path("skus")) {
            for (JsonNode spec : sku.path("specs")) {
                if (specValue.equals(spec.path("value").asText())) {
                    return Long.parseLong(sku.path("skuId").asText());
                }
            }
        }
        throw new AssertionError("未找到规格 " + specValue + " 对应的 SKU");
    }

    private JsonNode skuNode(JsonNode productDetail, long skuId) {
        for (JsonNode sku : productDetail.path("skus")) {
            if (Long.parseLong(sku.path("skuId").asText()) == skuId) return sku;
        }
        throw new AssertionError("未找到 SKU " + skuId);
    }
}
