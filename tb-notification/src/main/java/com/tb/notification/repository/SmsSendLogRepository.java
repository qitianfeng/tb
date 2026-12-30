package com.tb.notification.repository;

import com.tb.notification.domain.SmsSendLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SmsSendLogRepository extends JpaRepository<SmsSendLog, Long> {
    boolean existsByDedupKey(String dedupKey);
}
