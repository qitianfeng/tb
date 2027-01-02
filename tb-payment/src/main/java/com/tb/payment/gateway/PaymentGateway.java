package com.tb.payment.gateway;

public interface PaymentGateway {
    String sign(String paymentNo, long amount, String notifyId, String timestamp);
    void verify(String paymentNo, long amount, String notifyId, String timestamp, String signature);
    void refund(String paymentNo, String refundNo, long amount);
}
