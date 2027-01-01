package com.tb.refund.service;

import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.Channel;
import com.tb.common.contract.LatePaymentCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.LatePaymentHandler;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.JsonUtil;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.refund.domain.Refund;
import com.tb.refund.repository.RefundRepository;
import com.tb.trade.domain.Order;
import com.tb.trade.service.OrderService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class LatePaymentHandlerImpl implements LatePaymentHandler {
    private final RefundRepository refundRepository;
    private final OrderService orderService;
    private final PaymentGateway paymentGateway;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectProvider<AuditPort> auditPort;
    private final ObjectProvider<NotificationPort> notificationPort;

    public LatePaymentHandlerImpl(RefundRepository refundRepository, OrderService orderService,
                                  PaymentGateway paymentGateway, SnowflakeIdGenerator idGenerator,
                                  TimeProvider timeProvider, ObjectProvider<AuditPort> auditPort,
                                  ObjectProvider<NotificationPort> notificationPort) {
        this.refundRepository = refundRepository;
        this.orderService = orderService;
        this.paymentGateway = paymentGateway;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.auditPort = auditPort;
        this.notificationPort = notificationPort;
    }

    @Override
    @Transactional
    public void handle(LatePaymentCommand command) {
        Order order = orderService.requireByNo(command.orderNo());
        if (refundRepository.findByOrderIdAndType(order.id, "LATE_PAYMENT_AFTER_CLOSE").isPresent()) {
            return;
        }
        Instant now = timeProvider.now();
        Refund refund = new Refund();
        refund.id = idGenerator.nextId();
        refund.refundNo = idGenerator.nextString();
        refund.orderId = order.id;
        refund.orderNo = order.orderNo;
        refund.shopId = order.shopId;
        refund.userId = order.userId;
        refund.amount = command.amount();
        refund.type = "LATE_PAYMENT_AFTER_CLOSE";
        refund.status = "REFUNDED";
        refund.restockRequired = false;
        refund.activeKey = null;
        refund.previousStatus = "CANCELLED";
        refund.reason = "LATE_PAYMENT_AFTER_CLOSE";
        refund.handledBy = 0L;
        refund.handledAt = now;
        refund.refundedAt = now;
        refund.deadline = null;
        refund.createdAt = now;
        refund.updatedAt = now;
        refundRepository.saveAndFlush(refund);
        paymentGateway.refund(command.paymentNo(), refund.refundNo, command.amount());
        AuditPort ap = auditPort.getIfAvailable();
        if (ap != null) {
            ap.record(new AuditCommand(0L, "SYSTEM", "LATE_PAYMENT_REFUND", "REFUND", refund.refundNo,
                    "SUCCESS", JsonUtil.toJson(java.util.Collections.singletonMap("paymentNo", command.paymentNo()))));
        }
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            np.notify(new NotifyCommand("LATE_PAYMENT_REFUNDED", "REFUND", refund.refundNo, order.userId, "BUYER",
                    "迟到支付已退款：" + refund.refundNo, "订单 " + order.orderNo + " 已关闭，支付金额已自动退款",
                    List.of(Channel.IN_APP), null,
                    Map.of("refundNo", refund.refundNo, "orderNo", order.orderNo), now));
        }
    }
}
