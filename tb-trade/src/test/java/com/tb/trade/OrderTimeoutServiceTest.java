package com.tb.trade;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.PaymentLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.repository.OrderItemRepository;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.service.OrderStateMachine;
import com.tb.trade.service.OrderTimeoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderTimeoutServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private OrderRepository orderRepository;
    private OrderItemRepository orderItemRepository;
    private OrderStateMachine stateMachine;
    private InventoryService inventoryService;
    private PaymentLookupPort paymentPort;
    private NotificationPort notificationPort;
    private OrderTimeoutService service;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        orderItemRepository = mock(OrderItemRepository.class);
        stateMachine = mock(OrderStateMachine.class);
        inventoryService = mock(InventoryService.class);
        paymentPort = mock(PaymentLookupPort.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<PaymentLookupPort> pp = mock(ObjectProvider.class);
        when(pp.getIfAvailable()).thenReturn(paymentPort);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        service = new OrderTimeoutService(orderRepository, orderItemRepository, stateMachine,
                inventoryService, pp, np, () -> NOW);
    }

    private static Order order(String status, Instant deadline) {
        Order o = new Order();
        o.id = 1L;
        o.orderNo = "O1";
        o.userId = 7L;
        o.shopId = 20L;
        o.status = status;
        o.payDeadline = deadline;
        return o;
    }

    private static OrderItem item(long skuId, int qty) {
        OrderItem i = new OrderItem();
        i.orderNo = "O1";
        i.skuId = skuId;
        i.quantity = qty;
        return i;
    }

    @Test
    void closeOneReleasesInventoryInSkuOrderAndClosesPayment() {
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PENDING_PAYMENT", NOW)));
        when(paymentPort.hasSuccessfulPayment("O1")).thenReturn(false);
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(orderItemRepository.findByOrderNoOrderByIdAsc("O1"))
                .thenReturn(new java.util.ArrayList<>(List.of(item(13L, 1), item(11L, 2), item(12L, 3))));

        assertTrue(service.closeOne("O1"));

        InOrder order = inOrder(paymentPort, inventoryService);
        order.verify(paymentPort).lockPaymentByOrderNo("O1");
        order.verify(paymentPort).hasSuccessfulPayment("O1");
        order.verify(inventoryService).release("O1", 11L, 2);
        order.verify(inventoryService).release("O1", 12L, 3);
        order.verify(inventoryService).release("O1", 13L, 1);
        order.verify(paymentPort).closeInitPayment("O1");
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void closeOneSkipsMissingNonPendingOrNotExpiredOrder() {
        assertFalse(service.closeOne("O1"));
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PAID", NOW.minusSeconds(10))));
        assertFalse(service.closeOne("O1"));
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PENDING_PAYMENT", NOW.plusSeconds(1))));
        assertFalse(service.closeOne("O1"));
        verify(stateMachine, never()).transit(anyString(), any(), any(), any(), any(), anyLong(), any());
        verify(inventoryService, never()).release(anyString(), anyLong(), anyInt());
    }

    @Test
    void closeOneSkipsWhenPaymentAlreadySucceeded() {
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PENDING_PAYMENT", NOW.minusSeconds(1))));
        when(paymentPort.hasSuccessfulPayment("O1")).thenReturn(true);
        assertFalse(service.closeOne("O1"));
        verify(stateMachine, never()).transit(anyString(), any(), any(), any(), any(), anyLong(), any());
        verify(inventoryService, never()).release(anyString(), anyLong(), anyInt());
        verify(paymentPort, never()).closeInitPayment(anyString());
    }

    @Test
    void closeOneStopsWhenCasLoses() {
        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PENDING_PAYMENT", NOW)));
        when(paymentPort.hasSuccessfulPayment("O1")).thenReturn(false);
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertFalse(service.closeOne("O1"));
        verify(orderItemRepository, never()).findByOrderNoOrderByIdAsc(anyString());
        verify(inventoryService, never()).release(anyString(), anyLong(), anyInt());
        verify(notificationPort, never()).notify(any());
    }

    @Test
    void closeOneWorksWithoutPaymentOrNotificationPorts() {
        @SuppressWarnings("unchecked")
        ObjectProvider<PaymentLookupPort> noPayment = mock(ObjectProvider.class);
        when(noPayment.getIfAvailable()).thenReturn(null);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> noNotify = mock(ObjectProvider.class);
        when(noNotify.getIfAvailable()).thenReturn(null);
        OrderTimeoutService isolated = new OrderTimeoutService(orderRepository, orderItemRepository, stateMachine,
                inventoryService, noPayment, noNotify, () -> NOW);

        when(orderRepository.findByOrderNo("O1")).thenReturn(Optional.of(order("PENDING_PAYMENT", NOW.minusSeconds(1))));
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(orderItemRepository.findByOrderNoOrderByIdAsc("O1"))
                .thenReturn(new java.util.ArrayList<>(List.of(item(11L, 1))));

        assertTrue(isolated.closeOne("O1"));
        verify(inventoryService).release("O1", 11L, 1);
    }
}
