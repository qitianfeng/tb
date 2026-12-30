package com.tb.refund.service;

import com.tb.refund.repository.RefundRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class RefundStateMachine {
    private final RefundRepository refundRepository;

    public RefundStateMachine(RefundRepository refundRepository) {
        this.refundRepository = refundRepository;
    }

    public boolean transferArbitrating(String refundNo, Instant now) {
        return refundRepository.casTransferArbitrating(refundNo, now) == 1;
    }

    public boolean agree(String refundNo, String expected, long handlerId, Instant now) {
        return refundRepository.casAgree(refundNo, expected, handlerId, now) == 1;
    }

    public boolean reject(String refundNo, String expected, long handlerId, String reason, Instant now) {
        return refundRepository.casReject(refundNo, expected, handlerId, reason, now) == 1;
    }
}
