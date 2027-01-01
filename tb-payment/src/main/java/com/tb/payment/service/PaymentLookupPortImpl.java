package com.tb.payment.service;

import com.tb.common.spi.PaymentLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.payment.repository.PaymentRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class PaymentLookupPortImpl implements PaymentLookupPort {
    private final PaymentRepository paymentRepository;
    private final TimeProvider timeProvider;

    public PaymentLookupPortImpl(PaymentRepository paymentRepository, TimeProvider timeProvider) {
        this.paymentRepository = paymentRepository;
        this.timeProvider = timeProvider;
    }

    @Override
    public boolean hasSuccessfulPayment(String orderNo) {
        return paymentRepository.findByOrderNo(orderNo).map(p -> "SUCCESS".equals(p.status)).orElse(false);
    }

    @Override
    public void closeInitPayment(String orderNo) {
        paymentRepository.closeInit(orderNo, timeProvider.now());
    }

    @Override
    public void lockPaymentByOrderNo(String orderNo) {
        paymentRepository.lockByOrderNo(orderNo);
    }

    @Override
    public Optional<String> findPaymentNoByOrderNo(String orderNo) {
        return paymentRepository.findByOrderNo(orderNo).map(p -> p.paymentNo);
    }
}
