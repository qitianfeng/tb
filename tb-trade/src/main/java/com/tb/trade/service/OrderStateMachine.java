package com.tb.trade.service;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.*;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.repository.OrderStatusLogRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class OrderStateMachine {
    private final OrderRepository orderRepository;
    private final OrderStatusLogRepository statusLogRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public OrderStateMachine(OrderRepository orderRepository, OrderStatusLogRepository statusLogRepository,
                             SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.orderRepository = orderRepository;
        this.statusLogRepository = statusLogRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    public boolean isIdempotentAction(OrderAction action) {
        return action == OrderAction.PAY_SUCCESS || action == OrderAction.TIMEOUT_CLOSE
                || action == OrderAction.AUTO_CONFIRM;
    }

    /**
     * 条件迁移，影响 1 行返回 true 并写状态日志；影响 0 行返回 false（由调用方决定幂等/40902）。
     */
    public boolean transit(String orderNo, OrderStatus expected, OrderStatus target, OrderAction action,
                           ActorType actorType, long actorId, String remark) {
        Instant now = timeProvider.now();
        int updated;
        switch (action) {
            case PAY_SUCCESS -> updated = orderRepository.casPaid(orderNo, now);
            case TIMEOUT_CLOSE -> updated = orderRepository.casTimeoutClose(orderNo, now);
            case SHIP -> updated = orderRepository.casShip(orderNo, now);
            case CONFIRM_RECEIPT, AUTO_CONFIRM -> updated = orderRepository.casConfirm(orderNo, now);
            case APPLY_REFUND -> updated = orderRepository.casApplyRefund(orderNo, expected.name(), now);
            case REFUND_AGREE -> updated = orderRepository.casRefundAgree(orderNo, now);
            case REFUND_REJECT -> updated = orderRepository.casRefundReject(orderNo, target.name(), now);
            default -> throw new IllegalArgumentException("unsupported action: " + action);
        }
        if (updated == 0) return false;
        Order order = orderRepository.findByOrderNo(orderNo).orElse(null);
        OrderStatusLog log = new OrderStatusLog();
        log.id = idGenerator.nextId();
        log.orderId = order == null ? 0L : order.id;
        log.orderNo = orderNo;
        log.fromStatus = expected == null ? null : expected.name();
        log.toStatus = target.name();
        log.action = action.name();
        log.actorType = actorType.name();
        log.actorId = actorId;
        log.remark = remark;
        log.createdAt = now;
        statusLogRepository.save(log);
        return true;
    }

    public void writeCreateLog(Order order, long actorId) {
        OrderStatusLog log = new OrderStatusLog();
        log.id = idGenerator.nextId();
        log.orderId = order.id;
        log.orderNo = order.orderNo;
        log.fromStatus = null;
        log.toStatus = OrderStatus.PENDING_PAYMENT.name();
        log.action = OrderAction.CREATE.name();
        log.actorType = ActorType.BUYER.name();
        log.actorId = actorId;
        log.remark = null;
        log.createdAt = order.createdAt;
        statusLogRepository.save(log);
    }
}
