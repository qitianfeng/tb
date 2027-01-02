package com.tb.notification.repository;

import com.tb.notification.domain.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {
    Page<Message> findByUserId(Long userId, Pageable pageable);
    long countByUserIdAndReadFlagFalse(Long userId);
    Optional<Message> findByIdAndUserId(Long id, Long userId);
    boolean existsByDedupKey(String dedupKey);
}
