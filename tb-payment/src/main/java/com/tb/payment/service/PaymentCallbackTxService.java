package com.tb.payment.service;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.Channel;
import com.tb.common.contract.LatePaymentCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.LatePaymentHandler;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.repository.PaymentRepository;
import com.tb.trade.domain.ActorType;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderAction;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
public class PaymentCallbackTxService {
    private final PaymentRepository paymentRepository;
    private final OrderService orderService;
    private final OrderStateMachine stateMachine;
    private final InventoryService inventoryService;
    private final PaymentNotifyLogService notifyLogService;
    private final ObjectProvider<LatePaymentHandler> latePaymentHandler;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final TimeProvider timeProvider;

    public PaymentCallbackTxService(PaymentRepository paymentRepository, OrderService orderService,
                                    OrderStateMachine stateMachine, InventoryService inventoryService,
                                    PaymentNotifyLogService notifyLogService,
                                    ObjectProvider<LatePaymentHandler> latePaymentHandler,
                                    ObjectProvider<NotificationPort> notificationPort, TimeProvider timeProvider) {
        this.paymentRepository = paymentRepository;
        this.orderService = orderService;
        this.stateMachine = stateMachine;
        this.inventoryService = inventoryService;
        this.notifyLogService = notifyLogService;
        this.latePaymentHandler = latePaymentHandler;
        this.notificationPort = notificationPort;
        this.timeProvider = timeProvider;
    }

    @Transactional
    public void process(String notifyId, String paymentNo, long amount, String result) {
        Instant now = timeProvider.now();
        Payment payment = paymentRepository.lockByPaymentNo(paymentNo)
                .orElseThrow(() -> new NotFoundException("支付单不存在"));
        if ("SUCCESS".equals(payment.status)) {
            notifyLogService.upsert(notifyId, paymentNo, amount, "OK", "OK", null);
            return;
        }
        Order order = orderService.requireByNo(payment.orderNo);
        if ("CLOSED".equals(payment.status) || OrderStatus.CANCELLED.name().equals(order.status)) {
            latePayment(payment, order, notifyId, amount, now);
            return;
        }
        boolean ok = stateMachine.transit(order.orderNo, OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                OrderAction.PAY_SUCCESS, ActorType.SYSTEM, 0L, null);
        if (!ok) {
            Order fresh = orderService.requireByNo(order.orderNo);
            if (OrderStatus.PAID.name().equals(fresh.status)) {
                // 订单已支付但支付单未同步（历史不一致数据）时补齐支付单状态
                payment.status = "SUCCESS";
                payment.paidAt = now;
                payment.updatedAt = now;
                paymentRepository.saveAndFlush(payment);
                notifyLogService.upsert(notifyId, paymentNo, amount, "OK", "OK", null);
                return;
            }
            if (OrderStatus.CANCELLED.name().equals(fresh.status)) {
                latePayment(payment, fresh, notifyId, amount, now);
                return;
            }
            throw new InvalidStateException("订单当前状态不可支付");
        }
        List<OrderItem> items = orderService.items(order.orderNo);
        items.sort(Comparator.comparingLong(i -> i.skuId));
        for (OrderItem item : items) {
            inventoryService.confirmSale(paymentNo, item.skuId, item.quantity);
        }
        payment.status = "SUCCESS";
        payment.paidAt = now;
        payment.updatedAt = now;
        paymentRepository.saveAndFlush(payment);
        notifyLogService.upsert(notifyId, paymentNo, amount, "OK", "OK", null);
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            np.notify(new NotifyCommand("PAYMENT_SUCCEEDED", "PAYMENT", paymentNo, order.userId, "BUYER",
                    "支付成功：订单 " + order.orderNo, "订单 " + order.orderNo + " 已支付成功",
                    List.of(Channel.IN_APP, Channel.SMS), "PAYMENT_SUCCEEDED",
                    Map.of("orderNo", order.orderNo, "paymentNo", paymentNo), now));
        }
    }

    private void latePayment(Payment payment, Order order, String notifyId, long amount, Instant now) {
        payment.status = "SUCCESS";
        payment.paidAt = now;
        payment.updatedAt = now;
        paymentRepository.saveAndFlush(payment);
        LatePaymentHandler handler = latePaymentHandler.getIfAvailable();
        if (handler != null) {
            handler.handle(new LatePaymentCommand(payment.paymentNo, order.orderNo, notifyId, amount, now));
        }
        notifyLogService.upsert(notifyId, payment.paymentNo, amount, "OK", "OK", null);
    }
}
