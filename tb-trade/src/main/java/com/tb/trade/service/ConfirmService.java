package com.tb.trade.service;

import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConfirmService {
    private static final Logger log = LoggerFactory.getLogger(ConfirmService.class);
    private final OrderService orderService;
    private final OrderStateMachine stateMachine;
    private final ShopService shopService;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final TimeProvider timeProvider;

    public ConfirmService(OrderService orderService, OrderStateMachine stateMachine, ShopService shopService,
                          ObjectProvider<NotificationPort> notificationPort, TimeProvider timeProvider) {
        this.orderService = orderService;
        this.stateMachine = stateMachine;
        this.shopService = shopService;
        this.notificationPort = notificationPort;
        this.timeProvider = timeProvider;
    }

    @Transactional
    public Map<String, Object> confirm(long userId, String orderNo) {
        Order order = orderService.requireByNo(orderNo);
        if (!order.userId.equals(userId)) throw new ForbiddenException("无权操作该订单");
        if (!OrderStatus.SHIPPED.name().equals(order.status)) {
            throw new InvalidStateException("仅已发货订单可确认收货");
        }
        boolean ok = stateMachine.transit(orderNo, OrderStatus.SHIPPED, OrderStatus.COMPLETED,
                OrderAction.CONFIRM_RECEIPT, ActorType.BUYER, userId, null);
        if (!ok) throw new InvalidStateException("订单状态已变化，请重试");
        notifyCompleted(order);
        Instant now = timeProvider.now();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("orderNo", orderNo);
        resp.put("status", OrderStatus.COMPLETED.name());
        resp.put("completedAt", now);
        return resp;
    }

    @Transactional
    public boolean autoConfirm(String orderNo) {
        Order order = orderService.requireByNo(orderNo);
        if (!OrderStatus.SHIPPED.name().equals(order.status)) return false;
        boolean ok = stateMachine.transit(orderNo, OrderStatus.SHIPPED, OrderStatus.COMPLETED,
                OrderAction.AUTO_CONFIRM, ActorType.SYSTEM, 0L, null);
        if (!ok) return false;
        notifyCompleted(order);
        log.info("job=AutoConfirmJob orderNo={} result=COMPLETED", orderNo);
        return true;
    }

    private void notifyCompleted(Order order) {
        NotificationPort np = notificationPort.getIfAvailable();
        if (np == null) return;
        Instant now = timeProvider.now();
        np.notify(new NotifyCommand("ORDER_COMPLETED", "ORDER", order.orderNo, order.userId, "BUYER",
                "订单已完成：" + order.orderNo, "订单 " + order.orderNo + " 已确认收货",
                List.of(Channel.IN_APP), null, Map.of("orderNo", order.orderNo), now));
        long merchantUserId;
        try {
            merchantUserId = shopService.getOwnerId(order.shopId);
        } catch (Exception e) {
            return;
        }
        np.notify(new NotifyCommand("ORDER_COMPLETED", "ORDER", order.orderNo, merchantUserId, "MERCHANT",
                "订单已完成：" + order.orderNo, "订单 " + order.orderNo + " 买家已确认收货",
                List.of(Channel.IN_APP), null, Map.of("orderNo", order.orderNo), now));
    }
}
