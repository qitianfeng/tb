package com.tb.payment.service;

import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import com.tb.payment.domain.Payment;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PaymentCallbackService {
    private static final Logger log = LoggerFactory.getLogger(PaymentCallbackService.class);
    private final PaymentGateway paymentGateway;
    private final PaymentRepository paymentRepository;
    private final PaymentNotifyLogService notifyLogService;
    private final PaymentCallbackTxService txService;

    public PaymentCallbackService(PaymentGateway paymentGateway, PaymentRepository paymentRepository,
                                  PaymentNotifyLogService notifyLogService, PaymentCallbackTxService txService) {
        this.paymentGateway = paymentGateway;
        this.paymentRepository = paymentRepository;
        this.notifyLogService = notifyLogService;
        this.txService = txService;
    }

    public void handle(String notifyId, String paymentNo, Long amount, String result,
                       String timestamp, String signature) {
        long safeAmount = amount == null ? 0L : amount;
        try {
            paymentGateway.verify(paymentNo, safeAmount, notifyId, timestamp, signature);
        } catch (RuntimeException e) {
            log.warn("event=BAD_SIGNATURE path=/api/payments/notify result=DENIED");
            if (notifyId != null && !notifyId.isBlank() && paymentNo != null) {
                try {
                    notifyLogService.recordFailure(notifyId, paymentNo, safeAmount, "BAD_SIGN", "BAD_SIGN");
                } catch (Exception ignored) { }
            }
            throw e;
        }
        if (notifyId == null || notifyId.isBlank() || notifyId.length() > 64
                || paymentNo == null || paymentNo.isBlank() || paymentNo.length() > 32
                || amount == null || amount < 0
                || (!"SUCCESS".equals(result) && !"FAIL".equals(result))) {
            throw new BadRequestException("回调参数不合法");
        }
        Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
        if (payment == null) {
            try { notifyLogService.recordFailure(notifyId, paymentNo, amount, "NOT_FOUND", "NOT_FOUND"); } catch (Exception ignored) { }
            throw new NotFoundException("支付单不存在");
        }
        if (payment.amount.longValue() != amount.longValue()) {
            try { notifyLogService.recordFailure(notifyId, paymentNo, amount, "BAD_AMOUNT", "BAD_AMOUNT"); } catch (Exception ignored) { }
            throw new BadRequestException("支付金额不一致");
        }
        if ("FAIL".equals(result)) {
            notifyLogService.recordSkipped(notifyId, paymentNo, amount, null);
            return;
        }
        if (notifyLogService.isProcessedOk(notifyId)) {
            return;
        }
        try {
            txService.process(notifyId, paymentNo, amount, result);
        } catch (RuntimeException e) {
            try {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (msg.length() > 200) msg = msg.substring(0, 200);
                notifyLogService.recordFailure(notifyId, paymentNo, amount, "OK", msg);
            } catch (Exception ignored) { }
            throw e;
        }
    }
}
