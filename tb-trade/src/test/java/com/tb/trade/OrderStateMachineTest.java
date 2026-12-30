package com.tb.trade;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.*;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.repository.OrderStatusLogRepository;
import com.tb.trade.service.OrderStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderStateMachineTest {
    private OrderRepository orderRepository;
    private OrderStatusLogRepository logRepository;
    private OrderStateMachine stateMachine;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        logRepository = mock(OrderStatusLogRepository.class);
        TimeProvider time = () -> Instant.parse("2026-12-27T12:00:00Z");
        stateMachine = new OrderStateMachine(orderRepository, logRepository, new SnowflakeIdGenerator(1), time);
        Order order = new Order();
        order.id = 1L;
        order.orderNo = "O1";
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order));
    }

    @Test
    void paySuccessWritesLogWhenCasSucceeds() {
        when(orderRepository.casPaid(eq("O1"), any())).thenReturn(1);
        assertTrue(stateMachine.transit("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                OrderAction.PAY_SUCCESS, ActorType.SYSTEM, 0L, null));
        verify(logRepository, times(1)).save(any(OrderStatusLog.class));
    }

    @Test
    void casFailureDoesNotWriteLog() {
        when(orderRepository.casShip(eq("O1"), any())).thenReturn(0);
        assertFalse(stateMachine.transit("O1", OrderStatus.PAID, OrderStatus.SHIPPED,
                OrderAction.SHIP, ActorType.MERCHANT, 2L, null));
        verify(logRepository, never()).save(any());
    }

    @Test
    void idempotentActionsAreRecognized() {
        assertTrue(stateMachine.isIdempotentAction(OrderAction.PAY_SUCCESS));
        assertTrue(stateMachine.isIdempotentAction(OrderAction.TIMEOUT_CLOSE));
        assertTrue(stateMachine.isIdempotentAction(OrderAction.AUTO_CONFIRM));
        assertFalse(stateMachine.isIdempotentAction(OrderAction.SHIP));
        assertFalse(stateMachine.isIdempotentAction(OrderAction.APPLY_REFUND));
    }
}
