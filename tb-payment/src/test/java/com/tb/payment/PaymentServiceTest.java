package com.tb.payment;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.payment.repository.PaymentRepository;
import com.tb.payment.service.PaymentCallbackService;
import com.tb.payment.service.PaymentService;
import com.tb.trade.domain.Order;
import com.tb.trade.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private PaymentRepository paymentRepository;
    private OrderService orderService;
    private PaymentGateway paymentGateway;
    private PaymentCallbackService callbackService;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        orderService = mock(OrderService.class);
        paymentGateway = mock(PaymentGateway.class);
        callbackService = mock(PaymentCallbackService.class);
        service = new PaymentService(paymentRepository, orderService, paymentGateway, callbackService,
                new SnowflakeIdGenerator(1), () -> NOW);
    }

    private static Order order(String status) {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O50";
        o.userId = 1L;
        o.status = status;
        o.payAmount = 6797L;
        o.payDeadline = NOW.plusSeconds(1800);
        return o;
    }

    private static Payment payment(String status) {
        Payment p = new Payment();
        p.id = 60L;
        p.paymentNo = "P60";
        p.orderId = 50L;
        p.orderNo = "O50";
        p.amount = 6797L;
        p.status = status;
        p.channel = "SANDBOX";
        return p;
    }

    @Test
    void createPaymentRejectsBodyAndValidatesOrderOwnershipAndState() {
        assertThrows(BadRequestException.class,
                () -> service.createPayment(1L, "O50", Map.of("amount", 1L)));
        assertThrows(BadRequestException.class,
                () -> service.createPayment(1L, "O50", Map.of("x", "y")));

        when(orderService.requireByNoForUser(1L, "O50")).thenThrow(new ForbiddenException("无权访问该订单"));
        assertThrows(ForbiddenException.class, () -> service.createPayment(1L, "O50", null));

        org.mockito.Mockito.doReturn(order("PAID")).when(orderService).requireByNoForUser(1L, "O50");
        assertThrows(InvalidStateException.class, () -> service.createPayment(1L, "O50", Map.of()));
        verify(paymentRepository, never()).saveAndFlush(any());
    }

    @Test
    void createPaymentCreatesInitPaymentAndReusesExistingInit() {
        when(orderService.requireByNoForUser(1L, "O50")).thenReturn(order("PENDING_PAYMENT"));
        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> resp = service.createPayment(1L, "O50", Map.of());
        assertEquals("INIT", resp.get("status"));
        assertEquals(6797L, resp.get("amount"));
        assertEquals("SANDBOX", resp.get("channel"));
        String paymentNo = (String) resp.get("paymentNo");
        @SuppressWarnings("unchecked")
        Map<String, Object> payParams = (Map<String, Object>) resp.get("payParams");
        assertEquals("/api/payments/" + paymentNo + "/sandbox", payParams.get("cashierUrl"));
        assertEquals(NOW.plusSeconds(1800), resp.get("expireAt"));

        Payment existing = payment("INIT");
        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.of(existing));
        Map<String, Object> again = service.createPayment(1L, "O50", null);
        assertEquals("P60", again.get("paymentNo"));
        verify(paymentRepository, org.mockito.Mockito.times(1)).saveAndFlush(any(Payment.class));
    }

    @Test
    void createPaymentRejectsNonInitPaymentAndMapsRace() {
        when(orderService.requireByNoForUser(1L, "O50")).thenReturn(order("PENDING_PAYMENT"));
        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.of(payment("SUCCESS")));
        assertThrows(InvalidStateException.class, () -> service.createPayment(1L, "O50", null));

        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenThrow(new DataIntegrityViolationException("dup"));
        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.of(payment("INIT")));
        assertEquals("P60", service.createPayment(1L, "O50", null).get("paymentNo"));

        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.empty());
        when(paymentRepository.findByOrderId(50L)).thenReturn(Optional.of(payment("CLOSED")));
        assertThrows(InvalidStateException.class, () -> service.createPayment(1L, "O50", null));
    }

    @Test
    void getChecksOwnershipAndReturnsFields() {
        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.get(1L, "P60"));

        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O50")).thenReturn(order("PENDING_PAYMENT"));
        Map<String, Object> view = service.get(1L, "P60");
        assertEquals("P60", view.get("paymentNo"));
        assertEquals("O50", view.get("orderNo"));
        assertEquals(6797L, view.get("amount"));
        assertEquals("INIT", view.get("status"));
        assertEquals(NOW.plusSeconds(1800), view.get("expireAt"));

        Order other = order("PENDING_PAYMENT");
        other.userId = 2L;
        when(orderService.requireByNo("O50")).thenReturn(other);
        assertThrows(ForbiddenException.class, () -> service.get(1L, "P60"));
    }

    @Test
    void sandboxCanPayDependsOnStatusAndDeadline() {
        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O50")).thenReturn(order("PENDING_PAYMENT"));
        assertEquals(true, service.sandbox(1L, "P60").get("canPay"));

        Order expired = order("PENDING_PAYMENT");
        expired.payDeadline = NOW.minusSeconds(1);
        when(orderService.requireByNo("O50")).thenReturn(expired);
        assertEquals(false, service.sandbox(1L, "P60").get("canPay"));

        when(orderService.requireByNo("O50")).thenReturn(order("PAID"));
        assertEquals(false, service.sandbox(1L, "P60").get("canPay"));

        when(paymentRepository.findByPaymentNo("P61")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.sandbox(1L, "P61"));
    }

    @Test
    void sandboxPayValidatesResultAndStateAndHandlesFailure() {
        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O50")).thenReturn(order("PENDING_PAYMENT"));
        assertThrows(BadRequestException.class, () -> service.sandboxPay(1L, "P60", "OTHER"));
        assertThrows(BadRequestException.class, () -> service.sandboxPay(1L, "P60", null));

        Map<String, Object> fail = service.sandboxPay(1L, "P60", "FAIL");
        assertEquals("FAIL", fail.get("result"));
        assertEquals("INIT", fail.get("paymentStatus"));
        assertEquals("PENDING_PAYMENT", fail.get("orderStatus"));
        verify(callbackService, never()).handle(anyString(), anyString(), anyLong(), anyString(), anyString(), anyString());

        when(paymentRepository.findByPaymentNo("P61")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.sandboxPay(1L, "P61", "SUCCESS"));

        when(paymentRepository.findByPaymentNo("P62")).thenReturn(Optional.of(payment("SUCCESS")));
        assertThrows(InvalidStateException.class, () -> service.sandboxPay(1L, "P62", "SUCCESS"));

        Order other = order("PENDING_PAYMENT");
        other.userId = 2L;
        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.of(payment("INIT")));
        when(orderService.requireByNo("O50")).thenReturn(other);
        assertThrows(ForbiddenException.class, () -> service.sandboxPay(1L, "P60", "SUCCESS"));
    }

    @Test
    void sandboxPaySuccessDelegatesToSignedCallback() {
        Payment init = payment("INIT");
        Payment paid = payment("SUCCESS");
        Order pending = order("PENDING_PAYMENT");
        Order paidOrder = order("PAID");
        when(paymentRepository.findByPaymentNo("P60")).thenReturn(Optional.of(init), Optional.of(paid));
        when(orderService.requireByNo("O50")).thenReturn(pending, paidOrder);
        when(paymentGateway.sign(eq("P60"), eq(6797L), anyString(), anyString())).thenReturn("sig");

        Map<String, Object> resp = service.sandboxPay(1L, "P60", "SUCCESS");
        assertEquals("SUCCESS", resp.get("result"));
        assertEquals("SUCCESS", resp.get("paymentStatus"));
        assertEquals("PAID", resp.get("orderStatus"));
        verify(callbackService).handle(anyString(), eq("P60"), eq(6797L), eq("SUCCESS"), anyString(), eq("sig"));
        assertTrue(resp.containsKey("paymentStatus"));
        assertFalse(resp.containsKey("amount"));
    }
}
