package com.tb.trade.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.inventory.InventoryService;
import com.tb.catalog.service.ProductService;
import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.DigestUtil;
import com.tb.common.util.MoneyUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.common.web.SystemException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.*;
import com.tb.trade.repository.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

@Service
public class OrderService {
    private static final Pattern IDEM_KEY = Pattern.compile("^[\\x21-\\x7E]{1,64}$");
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Duration PROCESSING_TAKEOVER = Duration.ofMinutes(5);

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusLogRepository statusLogRepository;
    private final AddressRepository addressRepository;
    private final IdempotencyRepository idempotencyRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductService productService;
    private final ShopService shopService;
    private final InventoryService inventoryService;
    private final OrderStateMachine stateMachine;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final TransactionTemplate transactionTemplate;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final ObjectMapper objectMapper;
    private final Duration paymentTimeout;

    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        OrderStatusLogRepository statusLogRepository, AddressRepository addressRepository,
                        IdempotencyRepository idempotencyRepository, CartItemRepository cartItemRepository,
                        ProductService productService, ShopService shopService, InventoryService inventoryService,
                        OrderStateMachine stateMachine, SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                        TransactionTemplate transactionTemplate, ObjectProvider<NotificationPort> notificationPort,
                        ObjectMapper objectMapper,
                        @org.springframework.beans.factory.annotation.Value("${tb.trade.payment-timeout:30m}") Duration paymentTimeout) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.statusLogRepository = statusLogRepository;
        this.addressRepository = addressRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.cartItemRepository = cartItemRepository;
        this.productService = productService;
        this.shopService = shopService;
        this.inventoryService = inventoryService;
        this.stateMachine = stateMachine;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.transactionTemplate = transactionTemplate;
        this.notificationPort = notificationPort;
        this.objectMapper = objectMapper;
        this.paymentTimeout = paymentTimeout;
    }

    public record AddressRequest(String receiver, String phone, String province, String city, String district, String detail) {}
    public record OrderCreateRequest(String source, List<String> cartItemIds, String skuId, Integer quantity,
                                     AddressRequest address, Long totalAmount) {}

    public Map<String, Object> createOrder(long userId, String idemKey, OrderCreateRequest req) {
        if (idemKey == null || !IDEM_KEY.matcher(idemKey).matches()) {
            throw new BadRequestException("Idempotency-Key 缺失或格式非法");
        }
        validateBasic(req);
        String digest = digest(req);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return transactionTemplate.execute(status -> createInTx(userId, idemKey, digest, req));
            } catch (PessimisticLockingFailureException e) {
                if (attempt == 1) throw new SystemException("系统繁忙，请稍后重试");
            }
        }
        throw new SystemException("系统繁忙，请稍后重试");
    }

    private void validateBasic(OrderCreateRequest req) {
        if (req == null) throw new BadRequestException("请求体不能为空");
        if (!"CART".equals(req.source()) && !"BUY_NOW".equals(req.source())) {
            throw new BadRequestException("source 非法");
        }
        if ("CART".equals(req.source())) {
            if (req.cartItemIds() == null || req.cartItemIds().isEmpty() || req.cartItemIds().size() > 100) {
                throw new BadRequestException("结算项数量需为1-100");
            }
            Set<String> seen = new HashSet<>();
            for (String id : req.cartItemIds()) {
                parseId(id, "购物车条目ID格式不正确");
                if (!seen.add(id)) throw new BadRequestException("结算项不能重复");
            }
        } else {
            parseId(req.skuId(), "SKU ID格式不正确");
            if (req.quantity() == null || req.quantity() < 1 || req.quantity() > 99) {
                throw new BadRequestException("数量需为1-99");
            }
        }
        if (req.address() == null) throw new BadRequestException("收货地址不能为空");
        AddressRequest a = req.address();
        if (a.receiver() == null || a.receiver().trim().isEmpty() || a.receiver().trim().length() > 50) {
            throw new BadRequestException("收货人需为1-50个字符");
        }
        if (a.phone() == null || !PHONE.matcher(a.phone()).matches()) throw new BadRequestException("收货手机号格式不正确");
        if (blank(a.province()) || blank(a.city()) || blank(a.district()) || blank(a.detail())) {
            throw new BadRequestException("收货地址不完整");
        }
        if (a.province().length() > 50 || a.city().length() > 50 || a.district().length() > 50 || a.detail().length() > 200) {
            throw new BadRequestException("收货地址过长");
        }
        if (req.totalAmount() != null && req.totalAmount() < 0) throw new BadRequestException("金额不能为负");
    }

    private String digest(OrderCreateRequest req) {
        StringBuilder sb = new StringBuilder();
        sb.append("source=").append(req.source()).append(";");
        if (req.cartItemIds() != null) {
            List<String> ids = new ArrayList<>(req.cartItemIds());
            ids.sort(String::compareTo);
            sb.append("cartItemIds=").append(String.join(",", ids)).append(";");
        }
        sb.append("skuId=").append(req.skuId() == null ? "" : req.skuId().trim()).append(";");
        sb.append("quantity=").append(req.quantity() == null ? "" : req.quantity()).append(";");
        AddressRequest a = req.address();
        sb.append("address=")
                .append(trim(a.receiver())).append("|").append(trim(a.phone())).append("|")
                .append(trim(a.province())).append("|").append(trim(a.city())).append("|")
                .append(trim(a.district())).append("|").append(trim(a.detail())).append(";");
        sb.append("totalAmount=").append(req.totalAmount() == null ? "" : req.totalAmount());
        return DigestUtil.sha256Hex(sb.toString());
    }

    private Map<String, Object> createInTx(long userId, String idemKey, String digest, OrderCreateRequest req) {
        Instant now = timeProvider.now();
        IdempotencyRecord record = idempotencyRepository.findByUserIdAndIdemKey(userId, idemKey).orElse(null);
        if (record != null && !record.expireAt.isAfter(now)) {
            idempotencyRepository.delete(record);
            idempotencyRepository.flush();
            record = null;
        }
        if (record != null) {
            IdempotencyRecord locked = idempotencyRepository.lockByUserIdAndIdemKey(userId, idemKey).orElse(record);
            if (locked.expireAt.isAfter(now)) {
                if (!digest.equals(locked.requestDigest)) throw new BadRequestException("幂等键与请求内容不一致");
                if ("SUCCESS".equals(locked.status)) return parseSnapshot(locked.responseSnapshot);
                ensureProcessingTakeoverAllowed(locked, now);
                // PROCESSING 脏记录接管
                locked.updatedAt = now;
                locked.status = "PROCESSING";
                idempotencyRepository.save(locked);
            } else {
                idempotencyRepository.delete(locked);
                idempotencyRepository.flush();
                record = null;
            }
        }
        if (record == null) {
            int inserted = idempotencyRepository.insertIgnore(idGenerator.nextId(), userId, idemKey, digest,
                    now.plus(Duration.ofHours(24)), now);
            if (inserted == 0) {
                IdempotencyRecord locked = idempotencyRepository.lockByUserIdAndIdemKey(userId, idemKey)
                        .orElseThrow(() -> new SystemException("幂等记录异常"));
                if (locked.expireAt.isAfter(now)) {
                    if (!digest.equals(locked.requestDigest)) throw new BadRequestException("幂等键与请求内容不一致");
                    if ("SUCCESS".equals(locked.status)) return parseSnapshot(locked.responseSnapshot);
                    ensureProcessingTakeoverAllowed(locked, now);
                    locked.updatedAt = now;
                    idempotencyRepository.save(locked);
                } else {
                    idempotencyRepository.delete(locked);
                    idempotencyRepository.flush();
                    int re = idempotencyRepository.insertIgnore(idGenerator.nextId(), userId, idemKey, digest,
                            now.plus(Duration.ofHours(24)), now);
                    if (re == 0) throw new SystemException("幂等记录异常");
                }
            }
        }

        List<Line> lines = new ArrayList<>();
        List<CartItem> cartItems = new ArrayList<>();
        if ("CART".equals(req.source())) {
            for (String idText : req.cartItemIds()) {
                long id = parseId(idText, "购物车条目ID格式不正确");
                CartItem ci = cartItemRepository.lockById(id).orElseThrow(() -> new NotFoundException("购物车条目不存在"));
                if (!ci.userId.equals(userId)) throw new ForbiddenException("无权操作该购物车条目");
                cartItems.add(ci);
                lines.add(resolveLine(ci.skuId, ci.quantity));
            }
        } else {
            lines.add(resolveLine(parseId(req.skuId(), "SKU ID格式不正确"), req.quantity()));
        }
        // 同 SKU 合并
        Map<Long, Line> merged = new TreeMap<>();
        for (Line l : lines) {
            Line ex = merged.get(l.skuId);
            if (ex == null) merged.put(l.skuId, new Line(l.skuId, l.quantity, l.sku, l.spu, l.shop));
            else ex.quantity += l.quantity;
        }
        List<Line> allLines = new ArrayList<>(merged.values());
        Map<Long, List<Line>> byShop = new TreeMap<>();
        for (Line l : allLines) {
            byShop.computeIfAbsent(l.shop.id, k -> new ArrayList<>()).add(l);
        }
        List<Order> orders = new ArrayList<>();
        List<List<Line>> orderLines = new ArrayList<>();
        long total = 0;
        for (Map.Entry<Long, List<Line>> e : byShop.entrySet()) {
            long itemAmount = 0;
            for (Line l : e.getValue()) itemAmount = addAmount(itemAmount, lineAmount(l.sku.price(), l.quantity));
            long shippingFee = e.getValue().get(0).shop.shippingFee;
            long payAmount = addAmount(itemAmount, shippingFee);
            total = addAmount(total, payAmount);
            Order order = new Order();
            order.id = idGenerator.nextId();
            order.orderNo = idGenerator.nextString();
            order.userId = userId;
            order.shopId = e.getKey();
            order.status = OrderStatus.PENDING_PAYMENT.name();
            order.itemAmount = itemAmount;
            order.shippingFee = shippingFee;
            order.payAmount = payAmount;
            order.payDeadline = now.plus(paymentTimeout);
            order.createdAt = now;
            order.updatedAt = now;
            orders.add(order);
            orderLines.add(e.getValue());
        }
        if (req.totalAmount() != null && req.totalAmount() != total) {
            throw new BadRequestException("订单金额不正确");
        }
        // 按 skuId 升序预占
        List<ReserveItem> reserves = new ArrayList<>();
        for (int i = 0; i < orders.size(); i++) {
            for (Line l : orderLines.get(i)) {
                reserves.add(new ReserveItem(l.skuId, l.quantity, orders.get(i).orderNo));
            }
        }
        reserves.sort(Comparator.comparingLong(r -> r.skuId));
        for (ReserveItem r : reserves) {
            inventoryService.reserve(r.orderNo, r.skuId, r.quantity);
        }
        orderRepository.saveAll(orders);
        orderRepository.flush();
        AddressRequest ar = req.address();
        for (int i = 0; i < orders.size(); i++) {
            Order order = orders.get(i);
            for (Line l : orderLines.get(i)) {
                OrderItem oi = new OrderItem();
                oi.id = idGenerator.nextId();
                oi.orderId = order.id;
                oi.orderNo = order.orderNo;
                oi.spuId = l.spu.spuId();
                oi.skuId = l.skuId;
                oi.spuTitle = l.spu.title();
                oi.specText = productService.specText(l.skuId);
                oi.price = l.sku.price();
                oi.quantity = l.quantity;
                oi.itemAmount = lineAmount(l.sku.price(), l.quantity);
                orderItemRepository.save(oi);
            }
            Address addr = new Address();
            addr.id = idGenerator.nextId();
            addr.orderId = order.id;
            addr.orderNo = order.orderNo;
            addr.receiver = ar.receiver().trim();
            addr.phone = ar.phone();
            addr.province = ar.province().trim();
            addr.city = ar.city().trim();
            addr.district = ar.district().trim();
            addr.detail = ar.detail().trim();
            addressRepository.save(addr);
            stateMachine.writeCreateLog(order, userId);
        }
        if (!cartItems.isEmpty()) {
            cartItemRepository.deleteAll(cartItems);
            cartItemRepository.flush();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        List<Map<String, Object>> orderViews = new ArrayList<>();
        for (Order o : orders) {
            Map<String, Object> ov = new LinkedHashMap<>();
            ov.put("orderNo", o.orderNo);
            ov.put("shopId", Long.toString(o.shopId));
            ov.put("status", o.status);
            ov.put("itemAmount", o.itemAmount);
            ov.put("shippingFee", o.shippingFee);
            ov.put("payAmount", o.payAmount);
            ov.put("payDeadline", o.payDeadline);
            orderViews.add(ov);
        }
        data.put("orders", orderViews);
        IdempotencyRecord rec = idempotencyRepository.lockByUserIdAndIdemKey(userId, idemKey)
                .orElseThrow(() -> new SystemException("幂等记录异常"));
        try {
            rec.responseSnapshot = objectMapper.writeValueAsString(data);
        } catch (Exception e) {
            throw new SystemException("幂等快照保存失败");
        }
        rec.status = "SUCCESS";
        rec.updatedAt = timeProvider.now();
        idempotencyRepository.saveAndFlush(rec);
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            for (Order o : orders) {
                np.notify(new NotifyCommand("ORDER_CREATED", "ORDER", o.orderNo, userId, "BUYER",
                        "订单创建成功：" + o.orderNo, "订单 " + o.orderNo + " 已创建，请尽快支付",
                        List.of(Channel.IN_APP), null, Map.of("orderNo", o.orderNo), timeProvider.now()));
            }
        }
        return data;
    }

    private Line resolveLine(long skuId, int quantity) {
        SkuInfo sku = productService.getSku(skuId);
        if (sku == null) throw new NotFoundException("SKU不存在");
        SpuInfo spu = productService.getSpu(sku.spuId());
        if (spu == null || !"ON_SALE".equals(spu.status())) throw new NotFoundException("商品不存在或已下架");
        Shop shop = shopService.getById(spu.shopId());
        if (shop == null || !"ACTIVE".equals(shop.status)) throw new ForbiddenException("店铺未开通");
        return new Line(skuId, quantity, sku, spu, shop);
    }

    private static class Line {
        long skuId;
        int quantity;
        SkuInfo sku;
        SpuInfo spu;
        Shop shop;
        Line(long skuId, int quantity, SkuInfo sku, SpuInfo spu, Shop shop) {
            this.skuId = skuId; this.quantity = quantity; this.sku = sku; this.spu = spu; this.shop = shop;
        }
    }

    private record ReserveItem(long skuId, int quantity, String orderNo) {}

    private Map<String, Object> parseSnapshot(String json) {
        if (json == null || json.isBlank()) return Map.of("orders", List.of());
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new SystemException("幂等快照解析失败");
        }
    }

    public PageResult<Map<String, Object>> list(long userId, String status, int page, int size) {
        PageValidator.validate(page, size);
        if (status != null && !status.isBlank() && !isValidStatus(status)) {
            throw new BadRequestException("订单状态参数非法");
        }
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Order> result = (status == null || status.isBlank())
                ? orderRepository.findByUserId(userId, pr)
                : orderRepository.findByUserIdAndStatus(userId, status, pr);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Order o : result.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderNo", o.orderNo);
            m.put("shopId", Long.toString(o.shopId));
            m.put("shopName", shopService.getShopName(o.shopId));
            m.put("status", o.status);
            m.put("payAmount", o.payAmount);
            m.put("itemCount", orderItemRepository.countByOrderId(o.id));
            m.put("createdAt", o.createdAt);
            m.put("payDeadline", o.payDeadline);
            list.add(m);
        }
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    public Map<String, Object> detail(long userId, String orderNo) {
        Order order = requireByNo(orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权访问该订单");
        return detailMap(order, true);
    }

    public Order requireByNo(String orderNo) {
        return orderRepository.findByOrderNo(orderNo).orElseThrow(() -> new NotFoundException("订单不存在"));
    }

    public Order requireByNoForUser(long userId, String orderNo) {
        Order order = requireByNo(orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权访问该订单");
        return order;
    }

    public List<OrderItem> items(String orderNo) {
        return orderItemRepository.findByOrderNoOrderByIdAsc(orderNo);
    }

    public Address address(String orderNo) {
        return addressRepository.findByOrderNo(orderNo).orElse(null);
    }

    public Map<String, Object> detailMap(Order order, boolean withLogs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderNo", order.orderNo);
        m.put("shopId", Long.toString(order.shopId));
        m.put("shopName", shopService.getShopName(order.shopId));
        m.put("status", order.status);
        m.put("previousStatus", order.previousStatus);
        m.put("itemAmount", order.itemAmount);
        m.put("shippingFee", order.shippingFee);
        m.put("payAmount", order.payAmount);
        m.put("payDeadline", order.payDeadline);
        m.put("paidAt", order.paidAt);
        m.put("shippedAt", order.shippedAt);
        m.put("completedAt", order.completedAt);
        m.put("cancelledAt", order.cancelledAt);
        m.put("refundedAt", order.refundedAt);
        m.put("cancelReason", order.cancelReason);
        List<Map<String, Object>> items = new ArrayList<>();
        for (OrderItem oi : orderItemRepository.findByOrderIdOrderByIdAsc(order.id)) {
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("orderItemId", Long.toString(oi.id));
            im.put("spuId", Long.toString(oi.spuId));
            im.put("skuId", Long.toString(oi.skuId));
            im.put("spuTitle", oi.spuTitle);
            im.put("specText", oi.specText);
            im.put("price", oi.price);
            im.put("quantity", oi.quantity);
            im.put("itemAmount", oi.itemAmount);
            items.add(im);
        }
        m.put("items", items);
        Address addr = addressRepository.findByOrderId(order.id).orElse(null);
        if (addr != null) {
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("receiver", addr.receiver);
            am.put("phone", addr.phone);
            am.put("province", addr.province);
            am.put("city", addr.city);
            am.put("district", addr.district);
            am.put("detail", addr.detail);
            m.put("address", am);
        } else {
            m.put("address", null);
        }
        if (withLogs) {
            List<Map<String, Object>> logs = new ArrayList<>();
            for (OrderStatusLog l : statusLogRepository.findByOrderNoOrderByCreatedAtAscIdAsc(order.orderNo)) {
                Map<String, Object> lm = new LinkedHashMap<>();
                lm.put("fromStatus", l.fromStatus);
                lm.put("toStatus", l.toStatus);
                lm.put("action", l.action);
                lm.put("actorType", l.actorType);
                lm.put("actorId", Long.toString(l.actorId));
                lm.put("remark", l.remark);
                lm.put("createdAt", l.createdAt);
                logs.add(lm);
            }
            m.put("statusLogs", logs);
        }
        return m;
    }

    public boolean isValidStatus(String status) {
        try {
            OrderStatus.valueOf(status);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    private String trim(String s) { return s == null ? "" : s.trim(); }

    /** 历史脏 PROCESSING 需超过 5 分钟才允许接管（SPEC-017）；未到期视为处理中。 */
    private static void ensureProcessingTakeoverAllowed(IdempotencyRecord locked, Instant now) {
        if ("PROCESSING".equals(locked.status) && locked.updatedAt != null
                && locked.updatedAt.isAfter(now.minus(PROCESSING_TAKEOVER))) {
            throw new InvalidStateException("订单处理中，请稍后重试");
        }
    }

    private static long lineAmount(long price, int quantity) {
        try {
            return MoneyUtil.multiply(price, quantity);
        } catch (ArithmeticException e) {
            throw new BadRequestException("订单金额超出范围");
        }
    }

    private static long addAmount(long a, long b) {
        try {
            return Math.addExact(a, b);
        } catch (ArithmeticException e) {
            throw new BadRequestException("订单金额超出范围");
        }
    }

    private long parseId(String text, String msg) {
        if (text == null || text.isBlank()) throw new BadRequestException(msg);
        try {
            long id = Long.parseLong(text.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException(msg);
        }
    }
}
