package com.tb.payment;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.LatePaymentCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.LatePaymentHandler;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.repository.PaymentRepository;
import com.tb.payment.service.PaymentCallbackTxService;
import com.tb.payment.service.PaymentNotifyLogService;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentCallbackTxServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private PaymentRepository paymentRepository;
    private OrderService orderService;
    private OrderStateMachine stateMachine;
    private InventoryService inventoryService;
    private PaymentNotifyLogService notifyLogService;
    private LatePaymentHandler latePaymentHandler;
    private NotificationPort notificationPort;
    private PaymentCallbackTxService service;

    @BeforeEach
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        orderService = mock(OrderService.class);
        stateMachine = mock(OrderStateMachine.class);
        inventoryService = mock(InventoryService.class);
        notifyLogService = mock(PaymentNotifyLogService.class);
        latePaymentHandler = mock(LatePaymentHandler.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<LatePaymentHandler> lp = mock(ObjectProvider.class);
        when(lp.getIfAvailable()).thenReturn(latePaymentHandler);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        service = new PaymentCallbackTxService(paymentRepository, orderService, stateMachine,
                inventoryService, notifyLogService, lp, np, () -> NOW);
    }

    private static Payment payment(String status) {
        Payment p = new Payment();
        p.id = 1L;
        p.paymentNo = "P1";
        p.orderNo = "O1";
        p.amount = 6797L;
        p.status = status;
        return p;
    }

    private static Order order(String status) {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O1";
        o.userId = 1L;
        o.shopId = 20L;
        o.status = status;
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
    void successConfirmsSaleInSkuOrderAndMarksPaymentSuccess() {
        Payment p = payment("INIT");
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(p));
        when(orderService.requireByNo("O1")).thenReturn(order("PENDING_PAYMENT"));
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(orderService.items("O1")).thenReturn(new ArrayList<>(List.of(item(12L, 1), item(11L, 2))));

        service.process("N1", "P1", 6797L, "SUCCESS");

        InOrder order = inOrder(inventoryService);
        order.verify(inventoryService).confirmSale("P1", 11L, 2);
        order.verify(inventoryService).confirmSale("P1", 12L, 1);
        assertEquals("SUCCESS", p.status);
        assertEquals(NOW, p.paidAt);
        assertEquals(NOW, p.updatedAt);
        verify(paymentRepository).saveAndFlush(p);
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void alreadySuccessfulPaymentIsIdempotent() {
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(payment("SUCCESS")));
        service.process("N1", "P1", 6797L, "SUCCESS");
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
        verify(orderService, never()).requireByNo(anyString());
        verify(stateMachine, never()).transit(anyString(), any(), any(), any(), any(), anyLong(), any());
        verify(inventoryService, never()).confirmSale(anyString(), anyLong(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void missingPaymentIsNotFound() {
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.process("N1", "P1", 6797L, "SUCCESS"));
    }

    @Test
    void closedPaymentOrCancelledOrderTriggersLatePaymentRefund() {
        Payment closed = payment("CLOSED");
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(closed));
        when(orderService.requireByNo("O1")).thenReturn(order("CANCELLED"));

        service.process("N1", "P1", 6797L, "SUCCESS");
        assertEquals("SUCCESS", closed.status);
        assertEquals(NOW, closed.paidAt);
        verify(paymentRepository).saveAndFlush(closed);
        ArgumentCaptor<LatePaymentCommand> captor = ArgumentCaptor.forClass(LatePaymentCommand.class);
        verify(latePaymentHandler).handle(captor.capture());
        LatePaymentCommand cmd = captor.getValue();
        assertEquals("P1", cmd.paymentNo());
        assertEquals("O1", cmd.orderNo());
        assertEquals("N1", cmd.notifyId());
        assertEquals(6797L, cmd.amount());
        assertEquals(NOW, cmd.paidAt());
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
        verify(inventoryService, never()).confirmSale(anyString(), anyLong(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void casLosingToPaidOrderIsTreatedAsSuccessAndSyncsPayment() {
        Payment p = payment("INIT");
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(p));
        when(orderService.requireByNo("O1")).thenReturn(order("PENDING_PAYMENT"), order("PAID"));
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);

        service.process("N1", "P1", 6797L, "SUCCESS");
        assertEquals("SUCCESS", p.status);
        assertEquals(NOW, p.paidAt);
        assertEquals(NOW, p.updatedAt);
        verify(paymentRepository).saveAndFlush(p);
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
        verify(inventoryService, never()).confirmSale(anyString(), anyLong(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void casLosingToCancelledOrderGoesLatePaymentPath() {
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O1")).thenReturn(order("PENDING_PAYMENT"), order("CANCELLED"));
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);

        service.process("N1", "P1", 6797L, "SUCCESS");
        verify(latePaymentHandler).handle(any(LatePaymentCommand.class));
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
    }

    @Test
    void casLosingToInvalidStateRaisesConflict() {
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O1")).thenReturn(order("PENDING_PAYMENT"), order("REFUNDED"));
        when(stateMachine.transit(eq("O1"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);

        assertThrows(InvalidStateException.class, () -> service.process("N1", "P1", 6797L, "SUCCESS"));
        verify(notifyLogService, never()).upsert(anyString(), anyString(), anyLong(), anyString(), anyString(), any());
    }

    @Test
    void latePaymentStillMarksPaymentWhenHandlerMissing() {
        @SuppressWarnings("unchecked")
        ObjectProvider<LatePaymentHandler> noHandler = mock(ObjectProvider.class);
        when(noHandler.getIfAvailable()).thenReturn(null);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> noNotify = mock(ObjectProvider.class);
        when(noNotify.getIfAvailable()).thenReturn(null);
        PaymentCallbackTxService isolated = new PaymentCallbackTxService(paymentRepository, orderService,
                stateMachine, inventoryService, notifyLogService, noHandler, noNotify, () -> NOW);

        Payment closed = payment("CLOSED");
        when(paymentRepository.lockByPaymentNo("P1")).thenReturn(Optional.of(closed));
        when(orderService.requireByNo("O1")).thenReturn(order("CANCELLED"));
        isolated.process("N1", "P1", 6797L, "SUCCESS");
        assertEquals("SUCCESS", closed.status);
        verify(notifyLogService).upsert("N1", "P1", 6797L, "OK", "OK", null);
    }
}
