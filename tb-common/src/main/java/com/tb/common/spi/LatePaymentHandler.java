package com.tb.common.spi;

import com.tb.common.contract.LatePaymentCommand;

public interface LatePaymentHandler {
    void handle(LatePaymentCommand command);
}
