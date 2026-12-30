package com.tb.catalog.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class SearchService {
    private static final Set<String> SORTS = Set.of("default", "price_asc", "price_desc", "sales_desc");
    private final JdbcTemplate jdbcTemplate;
    private final CategoryService categoryService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SearchService(JdbcTemplate jdbcTemplate, CategoryService categoryService) {
        this.jdbcTemplate = jdbcTemplate;
        this.categoryService = categoryService;
    }

    public PageResult<Map<String, Object>> search(String keyword, String categoryId, String sort, int page, int size) {
        PageValidator.validate(page, size);
        String sortKey = (sort == null || sort.isBlank()) ? "default" : sort;
        if (!SORTS.contains(sortKey)) throw new BadRequestException("排序参数非法");
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.length() > 60) throw new BadRequestException("关键词不能超过60个字符");
        List<Long> categoryIds = null;
        if (categoryId != null && !categoryId.isBlank()) {
            long cid;
            try {
                cid = Long.parseLong(categoryId.trim());
                if (cid <= 0) throw new NumberFormatException();
            } catch (Exception e) {
                throw new BadRequestException("类目ID格式不正确");
            }
            if (!categoryService.existsAndEnabled(cid)) {
                return PageResult.empty(page, size);
            }
            categoryIds = categoryService.includeDescendants(cid);
        }
        StringBuilder where = new StringBuilder(" WHERE s.status = 'ON_SALE' AND sh.status = 'ACTIVE' ");
        List<Object> params = new ArrayList<>();
        if (!kw.isEmpty()) {
            where.append(" AND s.title LIKE ? ESCAPE '\\\\' ");
            params.add("%" + escapeLike(kw) + "%");
        }
        if (categoryIds != null && !categoryIds.isEmpty()) {
            where.append(" AND s.category_id IN (");
            for (int i = 0; i < categoryIds.size(); i++) {
                if (i > 0) where.append(",");
                where.append("?");
                params.add(categoryIds.get(i));
            }
            where.append(")");
        }
        String orderBy;
        switch (sortKey) {
            case "price_asc" -> orderBy = " ORDER BY min_price ASC, s.id ASC ";
            case "price_desc" -> orderBy = " ORDER BY min_price DESC, s.id ASC ";
            case "sales_desc" -> orderBy = " ORDER BY s.sold_count DESC, s.id ASC ";
            default -> orderBy = " ORDER BY s.sold_count DESC, s.on_sale_at DESC, s.id ASC ";
        }
        String base = "FROM spu s JOIN shop sh ON sh.id = s.shop_id " +
                "LEFT JOIN (SELECT spu_id, MIN(price) AS min_price, MAX(price) AS max_price FROM sku GROUP BY spu_id) p ON p.spu_id = s.id ";
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + base + where, Long.class, params.toArray());
        List<Object> queryParams = new ArrayList<>(params);
        queryParams.add(size);
        queryParams.add((page - 1) * size);
        String sql = "SELECT s.id, s.title, s.shop_id, s.sold_count, s.images, s.on_sale_at, p.min_price, p.max_price " +
                base + where + orderBy + " LIMIT ? OFFSET ?";
        List<Map<String, Object>> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("spuId", Long.toString(rs.getLong("id")));
            m.put("title", rs.getString("title"));
            m.put("shopId", Long.toString(rs.getLong("shop_id")));
            m.put("minPrice", rs.getLong("min_price"));
            m.put("maxPrice", rs.getLong("max_price"));
            m.put("soldCount", rs.getInt("sold_count"));
            m.put("image", firstImage(rs.getString("images")));
            java.sql.Timestamp ts = rs.getTimestamp("on_sale_at");
            m.put("onSaleAt", ts == null ? null : ts.toInstant());
            return m;
        }, queryParams.toArray());
        return PageResult.of(rows, total == null ? 0 : total, page, size);
    }

    private String firstImage(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return list.isEmpty() ? null : list.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private String escapeLike(String kw) {
        return kw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
