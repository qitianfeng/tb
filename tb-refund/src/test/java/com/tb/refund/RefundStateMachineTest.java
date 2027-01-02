package com.tb.refund;

import com.tb.refund.repository.RefundRepository;
import com.tb.refund.service.RefundStateMachine;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RefundStateMachineTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    @Test
    void mapsCasRowsToBoolean() {
        RefundRepository repo = mock(RefundRepository.class);
        RefundStateMachine sm = new RefundStateMachine(repo);
        when(repo.casTransferArbitrating("R1", NOW)).thenReturn(1);
        when(repo.casAgree("R1", "PENDING_MERCHANT", 2L, NOW)).thenReturn(1);
        when(repo.casReject("R1", "PENDING_MERCHANT", 2L, "no", NOW)).thenReturn(0);

        assertTrue(sm.transferArbitrating("R1", NOW));
        assertTrue(sm.agree("R1", "PENDING_MERCHANT", 2L, NOW));
        assertFalse(sm.reject("R1", "PENDING_MERCHANT", 2L, "no", NOW));
    }

    @Test
    void zeroRowsMeansFalse() {
        RefundRepository repo = mock(RefundRepository.class);
        RefundStateMachine sm = new RefundStateMachine(repo);
        when(repo.casTransferArbitrating(eq("R2"), any())).thenReturn(0);
        when(repo.casAgree(eq("R2"), any(), eq(1L), any())).thenReturn(0);
        when(repo.casReject(eq("R2"), any(), eq(1L), any(), any())).thenReturn(1);
        assertFalse(sm.transferArbitrating("R2", NOW));
        assertFalse(sm.agree("R2", "ARBITRATING", 1L, NOW));
        assertTrue(sm.reject("R2", "ARBITRATING", 1L, "no", NOW));
    }
}
