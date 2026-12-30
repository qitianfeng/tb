package com.tb.common.spi;

/** 交易模块通过该端口读取/关闭支付单，避免 trade 反向依赖 payment。 */
public interface PaymentLookupPort {
    boolean hasSuccessfulPayment(String orderNo);
    void closeInitPayment(String orderNo);
    /** 按订单锁定支付单（若存在），与回调保持一致的锁顺序，避免死锁。 */
    void lockPaymentByOrderNo(String orderNo);
}
