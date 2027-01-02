package com.tb.common.spi;

import com.tb.common.contract.AuditCommand;

public interface AuditPort {
    void record(AuditCommand command);
}
