package com.tb.common.spi;

import java.util.Optional;

/** 交易模块通过该端口读取/关闭支付单，避免 trade 反向依赖 payment。 */
public interface PaymentLookupPort {
    boolean hasSuccessfulPayment(String orderNo);
    void closeInitPayment(String orderNo);
    /** 按订单锁定支付单（若存在），与回调保持一致的锁顺序，避免死锁。 */
    void lockPaymentByOrderNo(String orderNo);
    /** 按订单查询支付单号（不存在返回空），供退款调用支付网关使用。 */
    Optional<String> findPaymentNoByOrderNo(String orderNo);
}
