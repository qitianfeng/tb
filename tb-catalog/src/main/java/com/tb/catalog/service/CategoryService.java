package com.tb.catalog.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.catalog.api.CategoryInfo;
import com.tb.catalog.domain.Category;
import com.tb.catalog.repository.CategoryRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.common.util.JsonUtil;
import com.tb.common.contract.AuditCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.CategoryLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class CategoryService implements CategoryLookupPort {
    private static final String CACHE_KEY = "tb:category:tree";
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");
    private final CategoryRepository categoryRepository;
    private final SpuRepository spuRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectProvider<AuditPort> auditPort;
    private final ObjectProvider<StringRedisTemplate> redis;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CategoryService(CategoryRepository categoryRepository, SpuRepository spuRepository,
                           SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                           ObjectProvider<AuditPort> auditPort, ObjectProvider<StringRedisTemplate> redis) {
        this.categoryRepository = categoryRepository;
        this.spuRepository = spuRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.auditPort = auditPort;
        this.redis = redis;
    }

    public record CategoryRequest(String parentId, String code, String name, Integer sort) {}
    public record StatusRequest(Boolean enabled) {}

    public List<Map<String, Object>> tree() {
        StringRedisTemplate rt = redis.getIfAvailable();
        if (rt != null) {
            try {
                String cached = rt.opsForValue().get(CACHE_KEY);
                if (cached != null && !cached.isBlank()) {
                    return objectMapper.readValue(cached, new TypeReference<List<Map<String, Object>>>() {});
                }
            } catch (Exception ignored) { }
        }
        List<Category> enabled = categoryRepository.findByStatusOrderBySortAscIdAsc("ENABLED");
        Map<Long, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (Category c : enabled) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", Long.toString(c.id));
            node.put("code", c.code);
            node.put("name", c.name);
            node.put("level", c.level);
            node.put("sort", c.sort);
            node.put("children", new ArrayList<Map<String, Object>>());
            nodes.put(c.id, node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Category c : enabled) {
            Map<String, Object> node = nodes.get(c.id);
            if (c.parentId != null && nodes.containsKey(c.parentId)) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) nodes.get(c.parentId).get("children");
                children.add(node);
            } else if (c.parentId == null) {
                roots.add(node);
            }
        }
        if (rt != null) {
            try {
                rt.opsForValue().set(CACHE_KEY, objectMapper.writeValueAsString(roots), java.time.Duration.ofMinutes(5));
            } catch (Exception ignored) { }
        }
        return roots;
    }

    public Map<String, Object> adminList(String status) {
        if (status != null && !status.isBlank() && !"ENABLED".equals(status) && !"DISABLED".equals(status)) {
            throw new BadRequestException("类目状态参数非法");
        }
        List<Category> list = (status == null || status.isBlank())
                ? categoryRepository.findAllByOrderByLevelAscSortAscIdAsc()
                : categoryRepository.findByStatusOrderByLevelAscSortAscIdAsc(status);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Category c : list) out.add(toMap(c));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("list", out);
        return resp;
    }

    @Transactional
    public Map<String, Object> create(CategoryRequest req) {
        String code = validateCode(req.code());
        String name = validateName(req.name());
        int sort = req.sort() == null ? 0 : req.sort();
        if (sort < 0) throw new BadRequestException("排序值不能为负");
        Long parentId = parseNullableId(req.parentId());
        int level = 1;
        if (parentId != null) {
            Category parent = categoryRepository.findById(parentId).orElseThrow(() -> new NotFoundException("父类目不存在"));
            if (parent.level >= 3) throw new BadRequestException("类目最多3级");
            level = parent.level + 1;
        }
        if (categoryRepository.existsByCode(code)) throw new BadRequestException("类目编码已存在");
        Instant now = timeProvider.now();
        Category c = new Category();
        c.id = idGenerator.nextId();
        c.parentId = parentId;
        c.code = code;
        c.name = name;
        c.level = level;
        c.sort = sort;
        c.status = "ENABLED";
        c.createdAt = now;
        c.updatedAt = now;
        try {
            categoryRepository.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("类目编码已存在");
        }
        audit("CATEGORY_CREATE", c.id, JsonUtil.toJson(java.util.Map.of("code", code)));
        evict();
        return toMap(c);
    }

    @Transactional
    public Map<String, Object> update(long id, CategoryRequest req) {
        Category c = categoryRepository.findById(id).orElseThrow(() -> new NotFoundException("类目不存在"));
        if (req.code() != null) {
            String code = validateCode(req.code());
            if (!code.equals(c.code) && categoryRepository.existsByCode(code)) {
                throw new BadRequestException("类目编码已存在");
            }
            c.code = code;
        }
        if (req.name() != null) c.name = validateName(req.name());
        if (req.sort() != null) {
            if (req.sort() < 0) throw new BadRequestException("排序值不能为负");
            c.sort = req.sort();
        }
        c.updatedAt = timeProvider.now();
        try {
            categoryRepository.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("类目编码已存在");
        }
        audit("CATEGORY_UPDATE", c.id, "{}");
        evict();
        return toMap(c);
    }

    @Transactional
    public Map<String, Object> updateStatus(long id, Boolean enabled) {
        if (enabled == null) throw new BadRequestException("enabled 不能为空");
        Category c = categoryRepository.findById(id).orElseThrow(() -> new NotFoundException("类目不存在"));
        c.status = enabled ? "ENABLED" : "DISABLED";
        c.updatedAt = timeProvider.now();
        categoryRepository.saveAndFlush(c);
        audit("CATEGORY_STATUS", c.id, JsonUtil.toJson(java.util.Map.of("enabled", enabled)));
        evict();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("id", Long.toString(c.id));
        resp.put("status", c.status);
        return resp;
    }

    @Transactional
    public void delete(long id) {
        Category c = categoryRepository.findById(id).orElseThrow(() -> new NotFoundException("类目不存在"));
        if (categoryRepository.existsByParentId(id)) throw new BadRequestException("存在子类目，无法删除");
        if (spuRepository.countByCategoryId(id) > 0) throw new BadRequestException("类目下存在商品，无法删除");
        categoryRepository.delete(c);
        audit("CATEGORY_DELETE", id, "{}");
        evict();
    }

    public CategoryInfo getInfo(long id) {
        Category c = categoryRepository.findById(id).orElse(null);
        if (c == null) return null;
        return new CategoryInfo(c.id, c.parentId, c.name, c.status, c.level);
    }

    public Category requireEnabled(long id) {
        Category c = categoryRepository.findById(id).orElseThrow(() -> new NotFoundException("类目不存在"));
        if (!"ENABLED".equals(c.status)) throw new BadRequestException("类目已停用");
        return c;
    }

    public List<Long> includeDescendants(long categoryId) {
        List<Long> ids = new ArrayList<>();
        ids.add(categoryId);
        List<Category> children = categoryRepository.findByParentId(categoryId);
        for (Category child : children) {
            ids.add(child.id);
            for (Category grand : categoryRepository.findByParentId(child.id)) {
                ids.add(grand.id);
            }
        }
        return ids;
    }

    @Override
    public boolean exists(long categoryId) {
        return categoryRepository.existsById(categoryId);
    }

    @Override
    public boolean existsAndEnabled(long categoryId) {
        Category c = categoryRepository.findById(categoryId).orElse(null);
        return c != null && "ENABLED".equals(c.status);
    }

    private void audit(String action, long id, String detail) {
        AuditPort ap = auditPort.getIfAvailable();
        if (ap != null) {
            ap.record(new AuditCommand(0L, "PLATFORM_ADMIN", action, "CATEGORY", Long.toString(id), "SUCCESS", detail));
        }
    }

    private void evict() {
        StringRedisTemplate rt = redis.getIfAvailable();
        if (rt != null) {
            try { rt.delete(CACHE_KEY); } catch (Exception ignored) { }
        }
    }

    private String validateCode(String code) {
        if (code == null || !CODE.matcher(code).matches()) throw new BadRequestException("类目编码需为1-32位字母数字下划线短横线");
        return code;
    }

    private String validateName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 30) throw new BadRequestException("类目名称需为1-30个字符");
        return n;
    }

    private Long parseNullableId(String value) {
        if (value == null || value.isBlank() || "0".equals(value.trim())) return null;
        try {
            long id = Long.parseLong(value.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException("父类目ID格式不正确");
        }
    }

    private Map<String, Object> toMap(Category c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", Long.toString(c.id));
        m.put("code", c.code);
        m.put("name", c.name);
        m.put("parentId", c.parentId == null ? null : Long.toString(c.parentId));
        m.put("level", c.level);
        m.put("sort", c.sort);
        m.put("status", c.status);
        return m;
    }
}
