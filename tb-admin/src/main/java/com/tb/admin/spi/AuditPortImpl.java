package com.tb.admin.spi;

import com.tb.admin.domain.AuditLog;
import com.tb.admin.repository.AuditLogRepository;
import com.tb.common.contract.AuditCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.TimeProvider;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AuditPortImpl implements AuditPort {
    private final AuditLogRepository repository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public AuditPortImpl(AuditLogRepository repository, SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.repository = repository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    @Override
    @Transactional
    public void record(AuditCommand command) {
        AuditLog log = new AuditLog();
        log.id = idGenerator.nextId();
        long actorId = command.actorId();
        String actorRole = command.actorRole();
        AuthPrincipal principal = AuthContext.current();
        if (principal != null) {
            if (actorId == 0L) actorId = principal.userId();
            if (actorRole == null || "SYSTEM".equals(actorRole)) {
                actorRole = principal.roles().contains("PLATFORM_ADMIN") ? "PLATFORM_ADMIN"
                        : principal.roles().contains("MERCHANT") ? "MERCHANT" : "BUYER";
            }
        }
        log.actorId = actorId;
        log.actorRole = actorRole == null ? "SYSTEM" : actorRole;
        log.action = command.action();
        log.objectType = command.objectType();
        log.objectId = command.objectId();
        log.result = command.result();
        log.detail = command.detailJson() == null ? "{}" : command.detailJson();
        log.traceId = MDC.get("traceId");
        log.createdAt = timeProvider.now();
        repository.save(log);
    }
}
