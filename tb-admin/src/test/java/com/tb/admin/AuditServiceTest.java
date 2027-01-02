package com.tb.admin;

import com.tb.admin.service.AuditService;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.PageResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditServiceTest {
    @Test
    void validatesPaging() {
        AuditService service = new AuditService(mock(JdbcTemplate.class));
        assertThrows(BadRequestException.class, () -> service.list(null, null, null, 0, 20));
        assertThrows(BadRequestException.class, () -> service.list(null, null, null, 1, 101));
    }

    @Test
    void listBuildsFiltersAndReturnsPage() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuditService service = new AuditService(jdbc);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(3L);
        Map<String, Object> row = Map.of("id", "1", "action", "SHOP_AUDIT");
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(row));

        PageResult<Map<String, Object>> page = service.list(" SHOP_AUDIT ", " SHOP ", " 5 ", 2, 10);
        assertEquals(3L, page.total());
        assertEquals(2, page.page());
        assertEquals(10, page.size());
        assertEquals(1, page.list().size());

        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> countArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(countSql.capture(), eq(Long.class), countArgs.capture());
        assertTrue(countSql.getValue().contains("action = ?"));
        assertTrue(countSql.getValue().contains("object_type = ?"));
        assertTrue(countSql.getValue().contains("object_id = ?"));
        assertEquals("SHOP_AUDIT", countArgs.getValue()[0]);
        assertEquals("SHOP", countArgs.getValue()[1]);
        assertEquals("5", countArgs.getValue()[2]);

        ArgumentCaptor<String> querySql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> queryArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(querySql.capture(), any(RowMapper.class), queryArgs.capture());
        assertTrue(querySql.getValue().contains("ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?"));
        assertEquals(5, queryArgs.getValue().length);
        assertEquals(10, queryArgs.getValue()[3]);
        assertEquals(10, queryArgs.getValue()[4]);
    }

    @Test
    void listHandlesBlankFiltersAndNullTotal() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuditService service = new AuditService(jdbc);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(null);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        PageResult<Map<String, Object>> page = service.list(" ", null, "", 1, 20);
        assertEquals(0L, page.total());
        assertTrue(page.list().isEmpty());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(sql.capture(), eq(Long.class), args.capture());
        assertTrue(!sql.getValue().contains("action = ?"));
        assertEquals(0, args.getValue().length);
    }
}
