package com.tb.catalog;

import com.tb.catalog.service.CategoryService;
import com.tb.catalog.service.SearchService;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.PageResult;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchServiceTest {
    private JdbcTemplate jdbcTemplate;
    private CategoryService categoryService;
    private SearchService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        categoryService = mock(CategoryService.class);
        service = new SearchService(jdbcTemplate, categoryService);
    }

    @Test
    void validatesPagingSortAndKeyword() {
        assertThrows(BadRequestException.class, () -> service.search("", null, null, 0, 20));
        assertThrows(BadRequestException.class, () -> service.search("", null, null, 1, 101));
        assertThrows(BadRequestException.class, () -> service.search("", null, "invalid", 1, 20));
        assertThrows(BadRequestException.class, () -> service.search("x".repeat(61), null, null, 1, 20));
        assertThrows(BadRequestException.class, () -> service.search("", "abc", null, 1, 20));
        assertThrows(BadRequestException.class, () -> service.search("", "0", null, 1, 20));
    }

    @Test
    void disabledCategoryReturnsEmptyWithoutQuerying() {
        when(categoryService.existsAndEnabled(30L)).thenReturn(false);
        PageResult<Map<String, Object>> page = service.search("裙", "30", "default", 1, 20);
        assertEquals(0, page.total());
        assertTrue(page.list().isEmpty());
        verify(jdbcTemplate, never()).queryForObject(anyString(), eq(Long.class), any(Object[].class));
    }

    @Test
    void searchBuildsEscapedSqlAndMapsRows() {
        when(categoryService.existsAndEnabled(30L)).thenReturn(true);
        when(categoryService.includeDescendants(30L)).thenReturn(List.of(30L, 31L));
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2L);
        Map<String, Object> row = Map.of("spuId", "10", "title", "连衣裙", "shopId", "20",
                "minPrice", 1999L, "maxPrice", 2999L, "soldCount", 5, "image", "http://a/1.jpg");
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(row));

        PageResult<Map<String, Object>> page = service.search(" 50%_裙 ", "30", "price_asc", 2, 10);
        assertEquals(2L, page.total());
        assertEquals(2, page.page());
        assertEquals(10, page.size());
        assertEquals(1, page.list().size());
        assertEquals("10", page.list().get(0).get("spuId"));

        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> countArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForObject(countSql.capture(), eq(Long.class), countArgs.capture());
        assertTrue(countSql.getValue().contains("s.status = 'ON_SALE'"));
        assertTrue(countSql.getValue().contains("sh.status = 'ACTIVE'"));
        assertTrue(countSql.getValue().contains("s.category_id IN (?,?)"));
        assertEquals("%50\\%\\_裙%", countArgs.getValue()[0]);
        assertEquals(30L, countArgs.getValue()[1]);
        assertEquals(31L, countArgs.getValue()[2]);

        ArgumentCaptor<String> querySql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> queryArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(querySql.capture(), any(RowMapper.class), queryArgs.capture());
        assertTrue(querySql.getValue().contains("ORDER BY min_price ASC, s.id ASC"));
        assertEquals(5, queryArgs.getValue().length);
        assertEquals(10, queryArgs.getValue()[3]);
        assertEquals(10, queryArgs.getValue()[4]);
    }

    @Test
    void defaultSortUsesSalesAndOnSaleTime() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        service.search(null, null, null, 1, 20);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertTrue(sql.getValue().contains("ORDER BY s.sold_count DESC, s.on_sale_at DESC, s.id ASC"));
    }

    @Test
    void salesDescAndPriceDescSorts() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        service.search("", null, "sales_desc", 1, 20);
        service.search("", null, "price_desc", 1, 20);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, org.mockito.Mockito.times(2)).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertTrue(sql.getAllValues().get(0).contains("ORDER BY s.sold_count DESC, s.id ASC"));
        assertTrue(sql.getAllValues().get(1).contains("ORDER BY min_price DESC, s.id ASC"));
    }
}
