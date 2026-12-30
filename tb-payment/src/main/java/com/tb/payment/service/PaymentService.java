package com.tb.payment.service;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.payment.repository.PaymentRepository;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.service.OrderService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final OrderService orderService;
    private final PaymentGateway paymentGateway;
    private final PaymentCallbackService callbackService;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public PaymentService(PaymentRepository paymentRepository, OrderService orderService,
                          PaymentGateway paymentGateway, PaymentCallbackService callbackService,
                          SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.paymentRepository = paymentRepository;
        this.orderService = orderService;
        this.paymentGateway = paymentGateway;
        this.callbackService = callbackService;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    @Transactional
    public Map<String, Object> createPayment(long userId, String orderNo, Map<String, Object> body) {
        if (body != null && !body.isEmpty()) {
            throw new BadRequestException("请求体必须为空或 {}，且不能包含 amount");
        }
        Order order = orderService.requireByNoForUser(userId, orderNo);
        if (!OrderStatus.PENDING_PAYMENT.name().equals(order.status)) {
            throw new InvalidStateException("订单当前状态不可支付");
        }
        Payment payment = paymentRepository.findByOrderId(order.id).orElse(null);
        if (payment != null) {
            if ("INIT".equals(payment.status)) return createView(payment, order);
            throw new InvalidStateException("支付单状态不允许创建");
        }
        Instant now = timeProvider.now();
        payment = new Payment();
        payment.id = idGenerator.nextId();
        payment.paymentNo = idGenerator.nextString();
        payment.orderId = order.id;
        payment.orderNo = order.orderNo;
        payment.amount = order.payAmount;
        payment.status = "INIT";
        payment.channel = "SANDBOX";
        payment.createdAt = now;
        payment.updatedAt = now;
        try {
            paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException e) {
            Payment existing = paymentRepository.findByOrderId(order.id).orElseThrow(() -> new InvalidStateException("支付单状态异常"));
            if ("INIT".equals(existing.status)) return createView(existing, order);
            throw new InvalidStateException("支付单状态不允许创建");
        }
        return createView(payment, order);
    }

    public Map<String, Object> get(long userId, String paymentNo) {
        Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElseThrow(() -> new NotFoundException("支付单不存在"));
        Order order = orderService.requireByNo(payment.orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权查看该支付单");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentNo", payment.paymentNo);
        m.put("orderNo", payment.orderNo);
        m.put("amount", payment.amount);
        m.put("status", payment.status);
        m.put("channel", payment.channel);
        m.put("paidAt", payment.paidAt);
        m.put("closedAt", payment.closedAt);
        m.put("expireAt", order.payDeadline);
        return m;
    }

    public Map<String, Object> sandbox(long userId, String paymentNo) {
        Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElseThrow(() -> new NotFoundException("支付单不存在"));
        Order order = orderService.requireByNo(payment.orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权查看该支付单");
        boolean canPay = "INIT".equals(payment.status) && OrderStatus.PENDING_PAYMENT.name().equals(order.status)
                && !timeProvider.now().isAfter(order.payDeadline);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentNo", payment.paymentNo);
        m.put("orderNo", payment.orderNo);
        m.put("amount", payment.amount);
        m.put("status", payment.status);
        m.put("expireAt", order.payDeadline);
        m.put("canPay", canPay);
        return m;
    }

    public Map<String, Object> sandboxPay(long userId, String paymentNo, String result) {
        if (!"SUCCESS".equals(result) && !"FAIL".equals(result)) {
            throw new BadRequestException("result 仅支持 SUCCESS/FAIL");
        }
        Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElseThrow(() -> new NotFoundException("支付单不存在"));
        Order order = orderService.requireByNo(payment.orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权操作该支付单");
        if (!"INIT".equals(payment.status) || !OrderStatus.PENDING_PAYMENT.name().equals(order.status)) {
            throw new InvalidStateException("支付单或订单状态不允许支付");
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        if ("FAIL".equals(result)) {
            resp.put("result", "FAIL");
            resp.put("paymentStatus", payment.status);
            resp.put("orderStatus", order.status);
            return resp;
        }
        String notifyId = "SB-" + idGenerator.nextString();
        String timestamp = Long.toString(timeProvider.now().getEpochSecond());
        String signature = paymentGateway.sign(payment.paymentNo, payment.amount, notifyId, timestamp);
        callbackService.handle(notifyId, payment.paymentNo, payment.amount, "SUCCESS", timestamp, signature);
        Payment freshPayment = paymentRepository.findByPaymentNo(paymentNo).orElse(payment);
        Order freshOrder = orderService.requireByNo(payment.orderNo);
        resp.put("result", "SUCCESS");
        resp.put("paymentStatus", freshPayment.status);
        resp.put("orderStatus", freshOrder.status);
        return resp;
    }

    private Map<String, Object> createView(Payment payment, Order order) {
        Map<String, Object> payParams = new LinkedHashMap<>();
        payParams.put("cashierUrl", "/api/payments/" + payment.paymentNo + "/sandbox");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paymentNo", payment.paymentNo);
        m.put("amount", payment.amount);
        m.put("status", payment.status);
        m.put("channel", payment.channel);
        m.put("payParams", payParams);
        m.put("expireAt", order.payDeadline);
        return m;
    }
}
