package com.tb.admin.service;

import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuditService {
    private final JdbcTemplate jdbcTemplate;

    public AuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public PageResult<Map<String, Object>> list(String action, String objectType, String objectId, int page, int size) {
        PageValidator.validate(page, size);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> params = new ArrayList<>();
        if (action != null && !action.isBlank()) {
            where.append(" AND action = ? ");
            params.add(action.trim());
        }
        if (objectType != null && !objectType.isBlank()) {
            where.append(" AND object_type = ? ");
            params.add(objectType.trim());
        }
        if (objectId != null && !objectId.isBlank()) {
            where.append(" AND object_id = ? ");
            params.add(objectId.trim());
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_log" + where, Long.class, params.toArray());
        List<Object> qp = new ArrayList<>(params);
        qp.add(size);
        qp.add((page - 1) * size);
        List<Map<String, Object>> rows = jdbcTemplate.query(
                "SELECT id, actor_id, actor_role, action, object_type, object_id, result, detail, trace_id, created_at " +
                        "FROM audit_log" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", Long.toString(rs.getLong("id")));
                    m.put("actorId", Long.toString(rs.getLong("actor_id")));
                    m.put("actorRole", rs.getString("actor_role"));
                    m.put("action", rs.getString("action"));
                    m.put("objectType", rs.getString("object_type"));
                    m.put("objectId", rs.getString("object_id"));
                    m.put("result", rs.getString("result"));
                    m.put("detail", rs.getString("detail"));
                    m.put("traceId", rs.getString("trace_id"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    m.put("createdAt", ts == null ? null : ts.toInstant());
                    return m;
                }, qp.toArray());
        return PageResult.of(rows, total == null ? 0 : total, page, size);
    }
}
