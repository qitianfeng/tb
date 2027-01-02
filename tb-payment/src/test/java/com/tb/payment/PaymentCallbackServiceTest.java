package com.tb.payment;

import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.payment.repository.PaymentRepository;
import com.tb.payment.service.PaymentCallbackService;
import com.tb.payment.service.PaymentCallbackTxService;
import com.tb.payment.service.PaymentNotifyLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentCallbackServiceTest {
    private PaymentGateway gateway;
    private PaymentRepository paymentRepository;
    private PaymentNotifyLogService notifyLogService;
    private PaymentCallbackTxService txService;
    private PaymentCallbackService service;

    @BeforeEach
    void setUp() {
        gateway = mock(PaymentGateway.class);
        paymentRepository = mock(PaymentRepository.class);
        notifyLogService = mock(PaymentNotifyLogService.class);
        txService = mock(PaymentCallbackTxService.class);
        service = new PaymentCallbackService(gateway, paymentRepository, notifyLogService, txService);
    }

    private static Payment payment() {
        Payment p = new Payment();
        p.id = 1L;
        p.paymentNo = "P1";
        p.orderNo = "O1";
        p.amount = 6797L;
        p.status = "INIT";
        return p;
    }

    @Test
    void badSignatureRecordsFailureAndRethrows() {
        doThrow(new ForbiddenException("回调验签失败"))
                .when(gateway).verify(eq("P1"), anyLong(), eq("N1"), anyString(), anyString());
        assertThrows(ForbiddenException.class,
                () -> service.handle("N1", "P1", 6797L, "SUCCESS", "123", "bad"));
        verify(notifyLogService).recordFailure("N1", "P1", 6797L, "BAD_SIGN", "BAD_SIGN");
    }

    @Test
    void badSignatureWithoutIdentifiersDoesNotRecordAndIgnoresLogFailure() {
        doThrow(new ForbiddenException("回调验签失败"))
                .when(gateway).verify(any(), anyLong(), any(), any(), any());
        assertThrows(ForbiddenException.class,
                () -> service.handle(null, "P1", 6797L, "SUCCESS", "123", "bad"));
        verify(notifyLogService, never()).recordFailure(any(), any(), anyLong(), any(), any());

        doThrow(new RuntimeException("db down")).when(notifyLogService)
                .recordFailure(anyString(), anyString(), anyLong(), anyString(), anyString());
        assertThrows(ForbiddenException.class,
                () -> service.handle("N1", "P1", 6797L, "SUCCESS", "123", "bad"));
    }

    @Test
    void rejectsInvalidParameters() {
        assertThrows(BadRequestException.class, () -> service.handle(null, "P1", 100L, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle(" ", "P1", 100L, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle("x".repeat(65), "P1", 100L, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle("N1", null, 100L, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle("N1", "P1", null, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle("N1", "P1", -1L, "SUCCESS", "123", "sig"));
        assertThrows(BadRequestException.class, () -> service.handle("N1", "P1", 100L, "OTHER", "123", "sig"));
        verify(paymentRepository, never()).findByPaymentNo(anyString());
    }

    @Test
    void unknownPaymentAndAmountMismatchAreRecorded() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.handle("N1", "P1", 100L, "SUCCESS", "123", "sig"));
        verify(notifyLogService).recordFailure("N1", "P1", 100L, "NOT_FOUND", "NOT_FOUND");

        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        assertThrows(BadRequestException.class, () -> service.handle("N1", "P1", 100L, "SUCCESS", "123", "sig"));
        verify(notifyLogService).recordFailure("N1", "P1", 100L, "BAD_AMOUNT", "BAD_AMOUNT");
        verify(txService, never()).process(anyString(), anyString(), anyLong(), anyString());
    }

    @Test
    void failResultIsSkippedWithoutProcessing() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        service.handle("N1", "P1", 6797L, "FAIL", "123", "sig");
        verify(notifyLogService).recordSkipped("N1", "P1", 6797L, null);
        verify(txService, never()).process(anyString(), anyString(), anyLong(), anyString());
    }

    @Test
    void processedNotifyIdIsIdempotent() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        when(notifyLogService.isProcessedOk("N1")).thenReturn(true);
        service.handle("N1", "P1", 6797L, "SUCCESS", "123", "sig");
        verify(txService, never()).process(anyString(), anyString(), anyLong(), anyString());
    }

    @Test
    void successDelegatesToTransactionService() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        when(notifyLogService.isProcessedOk("N1")).thenReturn(false);
        service.handle("N1", "P1", 6797L, "SUCCESS", "123", "sig");
        verify(txService).process("N1", "P1", 6797L, "SUCCESS");
    }

    @Test
    void processingFailureRecordsTruncatedErrorAndRethrows() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        doThrow(new IllegalStateException("x".repeat(300)))
                .when(txService).process("N1", "P1", 6797L, "SUCCESS");
        assertThrows(IllegalStateException.class,
                () -> service.handle("N1", "P1", 6797L, "SUCCESS", "123", "sig"));
        verify(notifyLogService).recordFailure(eq("N1"), eq("P1"), eq(6797L), eq("OK"), eq("x".repeat(200)));
    }

    @Test
    void processingFailureWithNullMessageUsesClassNameAndIgnoresLogFailure() {
        when(paymentRepository.findByPaymentNo("P1")).thenReturn(Optional.of(payment()));
        doThrow(new IllegalStateException())
                .when(txService).process("N1", "P1", 6797L, "SUCCESS");
        assertThrows(IllegalStateException.class,
                () -> service.handle("N1", "P1", 6797L, "SUCCESS", "123", "sig"));
        verify(notifyLogService).recordFailure("N1", "P1", 6797L, "OK", "IllegalStateException");
    }
}
