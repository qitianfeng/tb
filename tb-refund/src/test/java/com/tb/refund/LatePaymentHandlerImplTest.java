package com.tb.refund;

import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.LatePaymentCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.refund.domain.Refund;
import com.tb.refund.repository.RefundRepository;
import com.tb.refund.service.LatePaymentHandlerImpl;
import com.tb.trade.domain.Order;
import com.tb.trade.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LatePaymentHandlerImplTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private RefundRepository refundRepository;
    private OrderService orderService;
    private PaymentGateway paymentGateway;
    private AuditPort auditPort;
    private NotificationPort notificationPort;
    private LatePaymentHandlerImpl handler;

    @BeforeEach
    void setUp() {
        refundRepository = mock(RefundRepository.class);
        orderService = mock(OrderService.class);
        paymentGateway = mock(PaymentGateway.class);
        auditPort = mock(AuditPort.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AuditPort> ap = mock(ObjectProvider.class);
        when(ap.getIfAvailable()).thenReturn(auditPort);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        handler = new LatePaymentHandlerImpl(refundRepository, orderService, paymentGateway,
                new SnowflakeIdGenerator(1), () -> NOW, ap, np);
        Order order = new Order();
        order.id = 50L;
        order.orderNo = "O50";
        order.userId = 1L;
        order.shopId = 20L;
        order.status = "CANCELLED";
        when(orderService.requireByNo("O50")).thenReturn(order);
    }

    @Test
    void createsRefundedLatePaymentRecordAndRefunds() {
        when(refundRepository.findByOrderIdAndType(50L, "LATE_PAYMENT_AFTER_CLOSE")).thenReturn(Optional.empty());
        handler.handle(new LatePaymentCommand("P1", "O50", "N1", 6797L, NOW));

        ArgumentCaptor<Refund> captor = ArgumentCaptor.forClass(Refund.class);
        verify(refundRepository).saveAndFlush(captor.capture());
        Refund r = captor.getValue();
        assertEquals("LATE_PAYMENT_AFTER_CLOSE", r.type);
        assertEquals("REFUNDED", r.status);
        assertEquals(false, r.restockRequired);
        assertNull(r.activeKey);
        assertEquals("CANCELLED", r.previousStatus);
        assertEquals(6797L, r.amount);
        assertEquals(0L, r.handledBy);
        assertEquals(NOW, r.handledAt);
        assertEquals(NOW, r.refundedAt);
        assertNull(r.deadline);
        verify(paymentGateway).refund("P1", r.refundNo, 6797L);
        verify(auditPort).record(any(AuditCommand.class));
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void isIdempotentWhenLateRefundAlreadyExists() {
        when(refundRepository.findByOrderIdAndType(50L, "LATE_PAYMENT_AFTER_CLOSE"))
                .thenReturn(Optional.of(new Refund()));
        handler.handle(new LatePaymentCommand("P1", "O50", "N1", 6797L, NOW));
        verify(refundRepository, never()).saveAndFlush(any());
        verify(paymentGateway, never()).refund(any(), any(), anyLong());
        verify(auditPort, never()).record(any());
        verify(notificationPort, never()).notify(any());
    }

    @Test
    void worksWithoutOptionalPorts() {
        @SuppressWarnings("unchecked")
        ObjectProvider<AuditPort> noAudit = mock(ObjectProvider.class);
        when(noAudit.getIfAvailable()).thenReturn(null);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> noNotify = mock(ObjectProvider.class);
        when(noNotify.getIfAvailable()).thenReturn(null);
        LatePaymentHandlerImpl isolated = new LatePaymentHandlerImpl(refundRepository, orderService, paymentGateway,
                new SnowflakeIdGenerator(1), () -> NOW, noAudit, noNotify);
        when(refundRepository.findByOrderIdAndType(50L, "LATE_PAYMENT_AFTER_CLOSE")).thenReturn(Optional.empty());
        isolated.handle(new LatePaymentCommand("P1", "O50", "N1", 6797L, NOW));
        verify(refundRepository).saveAndFlush(any(Refund.class));
        verify(paymentGateway).refund(any(), any(), anyLong());
    }
}
