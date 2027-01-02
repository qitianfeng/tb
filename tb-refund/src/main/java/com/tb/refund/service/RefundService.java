package com.tb.refund.service;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.PaymentLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.JsonUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.common.web.SystemException;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.refund.domain.Refund;
import com.tb.refund.repository.RefundRepository;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.ActorType;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderAction;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import com.tb.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final Set<String> STATUSES = Set.of("PENDING_MERCHANT", "ARBITRATING", "REFUNDED", "REJECTED");

    private final RefundRepository refundRepository;
    private final RefundStateMachine refundStateMachine;
    private final OrderService orderService;
    private final OrderStateMachine orderStateMachine;
    private final ShopService shopService;
    private final InventoryService inventoryService;
    private final PaymentGateway paymentGateway;
    private final PaymentLookupPort paymentLookupPort;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectProvider<AuditPort> auditPort;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final UserService userService;
    private final Duration merchantDeadline;
    private final String adminPhone;

    public RefundService(RefundRepository refundRepository, RefundStateMachine refundStateMachine,
                         OrderService orderService, OrderStateMachine orderStateMachine, ShopService shopService,
                         InventoryService inventoryService, PaymentGateway paymentGateway,
                         PaymentLookupPort paymentLookupPort,
                         SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                         ObjectProvider<AuditPort> auditPort, ObjectProvider<NotificationPort> notificationPort,
                         UserService userService,
                         @Value("${tb.refund.merchant-deadline:48h}") Duration merchantDeadline,
                         @Value("${tb.admin.phone:}") String adminPhone) {
        this.refundRepository = refundRepository;
        this.refundStateMachine = refundStateMachine;
        this.orderService = orderService;
        this.orderStateMachine = orderStateMachine;
        this.shopService = shopService;
        this.inventoryService = inventoryService;
        this.paymentGateway = paymentGateway;
        this.paymentLookupPort = paymentLookupPort;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.auditPort = auditPort;
        this.notificationPort = notificationPort;
        this.userService = userService;
        this.merchantDeadline = merchantDeadline;
        this.adminPhone = adminPhone;
    }

    @Transactional
    public Map<String, Object> apply(long userId, String orderNo, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty() || r.length() > 200) throw new BadRequestException("退款理由需为1-200个字符");
        Order order = orderService.requireByNoForUser(userId, orderNo);
        if (!OrderStatus.PAID.name().equals(order.status)
                && !OrderStatus.SHIPPED.name().equals(order.status)
                && !OrderStatus.COMPLETED.name().equals(order.status)) {
            throw new InvalidStateException("订单当前状态不可申请退款");
        }
        if (refundRepository.existsByOrderIdAndStatusIn(order.id, List.of("PENDING_MERCHANT", "ARBITRATING"))) {
            throw new InvalidStateException("已有进行中的退款单");
        }
        OrderStatus current = OrderStatus.valueOf(order.status);
        boolean ok = orderStateMachine.transit(orderNo, current, OrderStatus.REFUNDING, OrderAction.APPLY_REFUND,
                ActorType.BUYER, userId, r);
        if (!ok) throw new InvalidStateException("订单状态已变化，请重试");
        Instant now = timeProvider.now();
        Refund refund = new Refund();
        refund.id = idGenerator.nextId();
        refund.refundNo = idGenerator.nextString();
        refund.orderId = order.id;
        refund.orderNo = order.orderNo;
        refund.shopId = order.shopId;
        refund.userId = userId;
        refund.amount = order.payAmount;
        refund.type = "ONLY_REFUND";
        refund.status = "PENDING_MERCHANT";
        refund.restockRequired = true;
        refund.activeKey = Long.toString(order.id);
        refund.previousStatus = order.status;
        refund.reason = r;
        refund.deadline = now.plus(merchantDeadline);
        refund.createdAt = now;
        refund.updatedAt = now;
        try {
            refundRepository.saveAndFlush(refund);
        } catch (DataIntegrityViolationException e) {
            throw new InvalidStateException("已有进行中的退款单");
        }
        long merchantUserId;
        try {
            merchantUserId = shopService.getOwnerId(order.shopId);
        } catch (Exception e) {
            merchantUserId = 0L;
        }
        if (merchantUserId > 0) {
            notify(merchantUserId, "MERCHANT", "REFUND_APPLIED", refund.refundNo, "退款申请：" + refund.refundNo,
                    "订单 " + order.orderNo + " 有新退款申请，请及时处理", List.of(Channel.IN_APP), "REFUND_APPLIED",
                    Map.of("refundNo", refund.refundNo, "orderNo", order.orderNo));
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("refundNo", refund.refundNo);
        resp.put("status", refund.status);
        resp.put("orderStatus", OrderStatus.REFUNDING.name());
        resp.put("amount", refund.amount);
        resp.put("deadline", refund.deadline);
        return resp;
    }

    public Map<String, Object> listByOrder(long userId, String orderNo) {
        Order order = orderService.requireByNoForUser(userId, orderNo);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Refund r : refundRepository.findByOrderNoOrderByCreatedAtDescIdDesc(order.orderNo)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("refundNo", r.refundNo);
            m.put("type", r.type);
            m.put("status", r.status);
            m.put("amount", r.amount);
            m.put("restockRequired", Boolean.TRUE.equals(r.restockRequired));
            m.put("reason", r.reason);
            m.put("createdAt", r.createdAt);
            m.put("deadline", r.deadline);
            list.add(m);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("list", list);
        return resp;
    }

    public Map<String, Object> detail(long userId, List<String> roles, String refundNo) {
        Refund r = refundRepository.findByRefundNo(refundNo).orElseThrow(() -> new NotFoundException("退款单不存在"));
        boolean allowed = r.userId.equals(userId);
        if (!allowed && roles.contains("PLATFORM_ADMIN")) allowed = true;
        if (!allowed && roles.contains("MERCHANT")) {
            Shop shop = shopService.getById(r.shopId);
            if (shop != null && shop.ownerId.equals(userId)) allowed = true;
        }
        if (!allowed) throw new ForbiddenException("无权查看该退款单");
        Map<String, Object> m = detailMap(r);
        Order order = orderService.requireByNo(r.orderNo);
        Map<String, Object> om = new LinkedHashMap<>();
        om.put("orderNo", order.orderNo);
        om.put("status", order.status);
        om.put("payAmount", order.payAmount);
        om.put("shopId", Long.toString(order.shopId));
        m.put("order", om);
        return m;
    }

    public PageResult<Map<String, Object>> merchantList(long userId, String status, int page, int size) {
        Shop shop = shopService.requireActiveByOwner(userId);
        PageValidator.validate(page, size);
        validateStatus(status);
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Refund> result = (status == null || status.isBlank())
                ? refundRepository.findByShopId(shop.id, pr)
                : refundRepository.findByShopIdAndStatus(shop.id, status, pr);
        return toPage(result, page, size);
    }

    @Transactional
    public Map<String, Object> merchantAgree(long userId, String refundNo) {
        shopService.requireActiveByOwner(userId);
        Refund r = refundRepository.findByRefundNo(refundNo).orElseThrow(() -> new NotFoundException("退款单不存在"));
        Shop shop = shopService.getById(r.shopId);
        if (shop == null || !shop.ownerId.equals(userId)) throw new ForbiddenException("无权处理该退款单");
        if (!"PENDING_MERCHANT".equals(r.status)) throw new InvalidStateException("退款单状态不允许处理");
        return doAgree(r, "PENDING_MERCHANT", userId, ActorType.MERCHANT, "REFUND_AGREE");
    }

    @Transactional
    public Map<String, Object> merchantReject(long userId, String refundNo, String reason) {
        String rsn = reason == null ? "" : reason.trim();
        if (rsn.isEmpty() || rsn.length() > 200) throw new BadRequestException("拒绝理由需为1-200个字符");
        shopService.requireActiveByOwner(userId);
        Refund r = refundRepository.findByRefundNo(refundNo).orElseThrow(() -> new NotFoundException("退款单不存在"));
        Shop shop = shopService.getById(r.shopId);
        if (shop == null || !shop.ownerId.equals(userId)) throw new ForbiddenException("无权处理该退款单");
        if (!"PENDING_MERCHANT".equals(r.status)) throw new InvalidStateException("退款单状态不允许处理");
        return doReject(r, "PENDING_MERCHANT", userId, ActorType.MERCHANT, rsn, "REFUND_REJECT");
    }

    public PageResult<Map<String, Object>> adminList(String status, int page, int size) {
        PageValidator.validate(page, size);
        validateStatus(status);
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Refund> result = (status == null || status.isBlank())
                ? refundRepository.findAll(pr)
                : refundRepository.findByStatus(status, pr);
        return toPage(result, page, size);
    }

    @Transactional
    public Map<String, Object> adminArbitrate(long adminId, String refundNo, Boolean approved, String reason) {
        if (approved == null) throw new BadRequestException("approved 不能为空");
        String rsn = reason == null ? null : reason.trim();
        if (!approved && (rsn == null || rsn.isEmpty() || rsn.length() > 200)) {
            throw new BadRequestException("驳回理由需为1-200个字符");
        }
        Refund r = refundRepository.findByRefundNo(refundNo).orElseThrow(() -> new NotFoundException("退款单不存在"));
        if (!"ARBITRATING".equals(r.status)) throw new InvalidStateException("仅仲裁中退款单可裁决");
        if (approved) {
            return doAgree(r, "ARBITRATING", adminId, ActorType.PLATFORM, "ARBITRATION_AGREE");
        }
        return doReject(r, "ARBITRATING", adminId, ActorType.PLATFORM, rsn, "ARBITRATION_REJECT");
    }

    @Transactional
    public boolean transferOne(String refundNo) {
        Refund r = refundRepository.findByRefundNo(refundNo).orElse(null);
        if (r == null || !"PENDING_MERCHANT".equals(r.status)) return false;
        Instant now = timeProvider.now();
        if (r.deadline != null && r.deadline.isAfter(now)) return false;
        if (!refundStateMachine.transferArbitrating(refundNo, now)) return false;
        notify(r.userId, "BUYER", "ARBITRATION_TRANSFERRED", refundNo, "退款已转平台仲裁：" + refundNo,
                "退款单 " + refundNo + " 已转平台仲裁", List.of(Channel.IN_APP), null, Map.of("refundNo", refundNo));
        long adminId = userService.adminUserId(adminPhone);
        if (adminId > 0) {
            notify(adminId, "PLATFORM", "ARBITRATION_TRANSFERRED", refundNo, "待仲裁退款：" + refundNo,
                    "退款单 " + refundNo + " 等待平台裁决", List.of(Channel.IN_APP), null, Map.of("refundNo", refundNo));
        } else {
            log.warn("platform admin recipient not found for arbitration refundNo={}", refundNo);
        }
        return true;
    }

    private Map<String, Object> doAgree(Refund r, String expected, long handlerId, ActorType actor, String auditAction) {
        Instant now = timeProvider.now();
        if (!refundStateMachine.agree(r.refundNo, expected, handlerId, now)) {
            throw new InvalidStateException("退款单状态已变化，请重试");
        }
        if (!orderStateMachine.transit(r.orderNo, OrderStatus.REFUNDING, OrderStatus.REFUNDED,
                OrderAction.REFUND_AGREE, actor, handlerId, null)) {
            throw new InvalidStateException("订单状态已变化，请重试");
        }
        String paymentNo = paymentLookupPort.findPaymentNoByOrderNo(r.orderNo)
                .filter(no -> !no.isBlank())
                .orElseThrow(() -> new SystemException("支付单不存在，无法退款"));
        paymentGateway.refund(paymentNo, r.refundNo, r.amount);
        if (Boolean.TRUE.equals(r.restockRequired)) {
            List<OrderItem> items = orderService.items(r.orderNo);
            items.sort(Comparator.comparingLong(i -> i.skuId));
            for (OrderItem item : items) {
                inventoryService.restock(r.refundNo, item.skuId, item.quantity, true);
            }
        }
        audit(handlerId, actor == ActorType.PLATFORM ? "PLATFORM_ADMIN" : "MERCHANT", auditAction, r.refundNo, "APPROVED", "{}");
        notify(r.userId, "BUYER", "REFUND_AGREED", r.refundNo, "退款成功：" + r.refundNo,
                "退款单 " + r.refundNo + " 已同意，退款金额 " + r.amount + " 分",
                List.of(Channel.IN_APP, Channel.SMS), "REFUND_AGREED",
                Map.of("refundNo", r.refundNo, "orderNo", r.orderNo));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("refundNo", r.refundNo);
        resp.put("status", "REFUNDED");
        resp.put("orderStatus", "REFUNDED");
        return resp;
    }

    private Map<String, Object> doReject(Refund r, String expected, long handlerId, ActorType actor,
                                         String reason, String auditAction) {
        Instant now = timeProvider.now();
        if (!refundStateMachine.reject(r.refundNo, expected, handlerId, reason, now)) {
            throw new InvalidStateException("退款单状态已变化，请重试");
        }
        OrderStatus prev;
        try {
            prev = OrderStatus.valueOf(r.previousStatus);
        } catch (Exception e) {
            prev = OrderStatus.PAID;
        }
        if (!orderStateMachine.transit(r.orderNo, OrderStatus.REFUNDING, prev, OrderAction.REFUND_REJECT,
                actor, handlerId, reason)) {
            throw new InvalidStateException("订单状态已变化，请重试");
        }
        audit(handlerId, actor == ActorType.PLATFORM ? "PLATFORM_ADMIN" : "MERCHANT", auditAction, r.refundNo, "REJECTED",
                JsonUtil.reasonDetail(reason));
        notify(r.userId, "BUYER", "REFUND_REJECTED", r.refundNo, "退款被拒绝：" + r.refundNo,
                "退款单 " + r.refundNo + " 被拒绝：" + reason,
                List.of(Channel.IN_APP, Channel.SMS), "REFUND_REJECTED",
                Map.of("refundNo", r.refundNo, "orderNo", r.orderNo));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("refundNo", r.refundNo);
        resp.put("status", "REJECTED");
        resp.put("orderStatus", prev.name());
        return resp;
    }

    private void audit(long actorId, String role, String action, String refundNo, String result, String detail) {
        AuditPort ap = auditPort.getIfAvailable();
        if (ap != null) {
            ap.record(new AuditCommand(actorId, role, action, "REFUND", refundNo, result, detail));
        }
    }

    private void notify(long userId, String role, String event, String bizNo, String title, String content,
                        List<Channel> channels, String templateCode, Map<String, String> params) {
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            np.notify(new NotifyCommand(event, "REFUND", bizNo, userId, role, title, content,
                    channels, templateCode, params, timeProvider.now()));
        }
    }

    private Map<String, Object> detailMap(Refund r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("refundNo", r.refundNo);
        m.put("orderNo", r.orderNo);
        m.put("shopId", Long.toString(r.shopId));
        m.put("userId", Long.toString(r.userId));
        m.put("amount", r.amount);
        m.put("type", r.type);
        m.put("status", r.status);
        m.put("restockRequired", Boolean.TRUE.equals(r.restockRequired));
        m.put("reason", r.reason);
        m.put("deadline", r.deadline);
        m.put("handledBy", r.handledBy == null ? null : Long.toString(r.handledBy));
        m.put("handledAt", r.handledAt);
        m.put("rejectReason", r.rejectReason);
        m.put("refundedAt", r.refundedAt);
        m.put("createdAt", r.createdAt);
        return m;
    }

    private PageResult<Map<String, Object>> toPage(Page<Refund> result, int page, int size) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Refund r : result.getContent()) list.add(detailMap(r));
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    private void validateStatus(String status) {
        if (status != null && !status.isBlank() && !STATUSES.contains(status)) {
            throw new BadRequestException("退款状态参数非法");
        }
    }
}
