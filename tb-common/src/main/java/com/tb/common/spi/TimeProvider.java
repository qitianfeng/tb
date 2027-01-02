package com.tb.common.spi;

import java.time.Instant;

public interface TimeProvider {
    Instant now();
}
