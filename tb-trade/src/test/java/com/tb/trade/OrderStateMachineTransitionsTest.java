package com.tb.trade;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.ActorType;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderAction;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.domain.OrderStatusLog;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.repository.OrderStatusLogRepository;
import com.tb.trade.service.OrderStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderStateMachineTransitionsTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private OrderRepository orderRepository;
    private OrderStatusLogRepository logRepository;
    private OrderStateMachine stateMachine;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        logRepository = mock(OrderStatusLogRepository.class);
        stateMachine = new OrderStateMachine(orderRepository, logRepository, new SnowflakeIdGenerator(1), () -> NOW);
        Order order = new Order();
        order.id = 9L;
        order.orderNo = "O1";
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order));
    }

    @Test
    void eachActionDispatchesToItsOwnCasQuery() {
        when(orderRepository.casPaid(eq("O1"), any())).thenReturn(1);
        when(orderRepository.casTimeoutClose(eq("O1"), any())).thenReturn(1);
        when(orderRepository.casShip(eq("O1"), any())).thenReturn(1);
        when(orderRepository.casConfirm(eq("O1"), any())).thenReturn(1);
        when(orderRepository.casApplyRefund(eq("O1"), eq("PAID"), any())).thenReturn(1);
        when(orderRepository.casRefundAgree(eq("O1"), any())).thenReturn(1);
        when(orderRepository.casRefundReject(eq("O1"), eq("PAID"), any())).thenReturn(1);

        assertTrue(stateMachine.transit("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                OrderAction.PAY_SUCCESS, ActorType.SYSTEM, 0L, null));
        assertTrue(stateMachine.transit("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED,
                OrderAction.TIMEOUT_CLOSE, ActorType.SYSTEM, 0L, "PAY_TIMEOUT"));
        assertTrue(stateMachine.transit("O1", OrderStatus.PAID, OrderStatus.SHIPPED,
                OrderAction.SHIP, ActorType.MERCHANT, 2L, null));
        assertTrue(stateMachine.transit("O1", OrderStatus.SHIPPED, OrderStatus.COMPLETED,
                OrderAction.CONFIRM_RECEIPT, ActorType.BUYER, 1L, null));
        assertTrue(stateMachine.transit("O1", OrderStatus.SHIPPED, OrderStatus.COMPLETED,
                OrderAction.AUTO_CONFIRM, ActorType.SYSTEM, 0L, null));
        assertTrue(stateMachine.transit("O1", OrderStatus.PAID, OrderStatus.REFUNDING,
                OrderAction.APPLY_REFUND, ActorType.BUYER, 1L, "reason"));
        assertTrue(stateMachine.transit("O1", OrderStatus.REFUNDING, OrderStatus.REFUNDED,
                OrderAction.REFUND_AGREE, ActorType.MERCHANT, 2L, null));
        assertTrue(stateMachine.transit("O1", OrderStatus.REFUNDING, OrderStatus.PAID,
                OrderAction.REFUND_REJECT, ActorType.MERCHANT, 2L, "no"));

        ArgumentCaptor<OrderStatusLog> captor = ArgumentCaptor.forClass(OrderStatusLog.class);
        verify(logRepository, org.mockito.Mockito.times(8)).save(captor.capture());
        OrderStatusLog first = captor.getAllValues().get(0);
        assertEquals(9L, first.orderId);
        assertEquals("O1", first.orderNo);
        assertEquals("PENDING_PAYMENT", first.fromStatus);
        assertEquals("PAID", first.toStatus);
        assertEquals("PAY_SUCCESS", first.action);
        assertEquals("SYSTEM", first.actorType);
        assertEquals(NOW, first.createdAt);
        OrderStatusLog refundApply = captor.getAllValues().get(5);
        assertEquals("PAID", refundApply.fromStatus);
        assertEquals("REFUNDING", refundApply.toStatus);
        assertEquals("APPLY_REFUND", refundApply.action);
        assertEquals("reason", refundApply.remark);
        OrderStatusLog refundReject = captor.getAllValues().get(7);
        assertEquals("PAID", refundReject.toStatus);
        assertEquals("REFUND_REJECT", refundReject.action);
    }

    @Test
    void unsupportedActionThrows() {
        assertThrows(IllegalArgumentException.class, () -> stateMachine.transit("O1",
                OrderStatus.PENDING_PAYMENT, OrderStatus.PENDING_PAYMENT, OrderAction.CREATE,
                ActorType.BUYER, 1L, null));
    }

    @Test
    void logUsesZeroOrderIdWhenOrderMissingAndAllowsNullExpected() {
        when(orderRepository.casPaid(eq("O1"), any())).thenReturn(1);
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.empty());
        assertTrue(stateMachine.transit("O1", null, OrderStatus.PAID, OrderAction.PAY_SUCCESS,
                ActorType.SYSTEM, 0L, null));
        ArgumentCaptor<OrderStatusLog> captor = ArgumentCaptor.forClass(OrderStatusLog.class);
        verify(logRepository).save(captor.capture());
        assertEquals(0L, captor.getValue().orderId);
        assertEquals(null, captor.getValue().fromStatus);
    }

    @Test
    void writeCreateLogRecordsPendingPaymentFromBuyer() {
        Order order = new Order();
        order.id = 77L;
        order.orderNo = "O77";
        order.createdAt = NOW;
        stateMachine.writeCreateLog(order, 5L);
        ArgumentCaptor<OrderStatusLog> captor = ArgumentCaptor.forClass(OrderStatusLog.class);
        verify(logRepository).save(captor.capture());
        OrderStatusLog log = captor.getValue();
        assertEquals(77L, log.orderId);
        assertEquals("O77", log.orderNo);
        assertEquals(null, log.fromStatus);
        assertEquals("PENDING_PAYMENT", log.toStatus);
        assertEquals("CREATE", log.action);
        assertEquals("BUYER", log.actorType);
        assertEquals(5L, log.actorId);
        assertEquals(NOW, log.createdAt);
    }
}
