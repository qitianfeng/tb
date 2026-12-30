package com.tb.common.spi;

import com.tb.common.contract.NotifyCommand;

public interface NotificationPort {
    void notify(NotifyCommand command);
}
