package com.tb.trade.service;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.PaymentLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.ActorType;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderAction;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.repository.OrderItemRepository;
import com.tb.trade.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
public class OrderTimeoutService {
    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutService.class);
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStateMachine stateMachine;
    private final InventoryService inventoryService;
    private final ObjectProvider<PaymentLookupPort> paymentLookupPort;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final TimeProvider timeProvider;

    public OrderTimeoutService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                               OrderStateMachine stateMachine, InventoryService inventoryService,
                               ObjectProvider<PaymentLookupPort> paymentLookupPort,
                               ObjectProvider<NotificationPort> notificationPort, TimeProvider timeProvider) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.stateMachine = stateMachine;
        this.inventoryService = inventoryService;
        this.paymentLookupPort = paymentLookupPort;
        this.notificationPort = notificationPort;
        this.timeProvider = timeProvider;
    }

    @Transactional
    public boolean closeOne(String orderNo) {
        Order order = orderRepository.findByOrderNo(orderNo).orElse(null);
        if (order == null || !OrderStatus.PENDING_PAYMENT.name().equals(order.status)) return false;
        Instant now = timeProvider.now();
        if (order.payDeadline != null && order.payDeadline.isAfter(now)) return false;
        PaymentLookupPort port = paymentLookupPort.getIfAvailable();
        if (port != null) port.lockPaymentByOrderNo(orderNo);
        if (port != null && port.hasSuccessfulPayment(orderNo)) {
            log.warn("order timeout close skipped because payment already SUCCESS orderNo={}", orderNo);
            return false;
        }
        boolean ok = stateMachine.transit(orderNo, OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED,
                OrderAction.TIMEOUT_CLOSE, ActorType.SYSTEM, 0L, "PAY_TIMEOUT");
        if (!ok) return false;
        List<OrderItem> items = orderItemRepository.findByOrderNoOrderByIdAsc(orderNo);
        items.sort(Comparator.comparingLong(i -> i.skuId));
        for (OrderItem item : items) {
            inventoryService.release(orderNo, item.skuId, item.quantity);
        }
        if (port != null) port.closeInitPayment(orderNo);
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            np.notify(new NotifyCommand("ORDER_CLOSED", "ORDER", orderNo, order.userId, "BUYER",
                    "订单已关闭：" + orderNo, "订单 " + orderNo + " 因超时未支付已关闭",
                    List.of(Channel.IN_APP, Channel.SMS), "ORDER_CLOSED",
                    Map.of("orderNo", orderNo), now));
        }
        log.info("job=OrderTimeoutCloseJob orderNo={} result=CLOSED", orderNo);
        return true;
    }
}
