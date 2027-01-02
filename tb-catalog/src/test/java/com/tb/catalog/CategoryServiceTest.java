package com.tb.catalog;

import com.tb.catalog.domain.Category;
import com.tb.catalog.repository.CategoryRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.catalog.service.CategoryService;
import com.tb.common.contract.AuditCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private CategoryRepository categoryRepository;
    private SpuRepository spuRepository;
    private AuditPort auditPort;
    private CategoryService service;

    @BeforeEach
    void setUp() {
        categoryRepository = mock(CategoryRepository.class);
        spuRepository = mock(SpuRepository.class);
        auditPort = mock(AuditPort.class);
        service = new CategoryService(categoryRepository, spuRepository, new SnowflakeIdGenerator(1),
                () -> NOW, provider(auditPort), provider(null));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(value);
        return p;
    }

    private static Category category(long id, Long parentId, int level, String status) {
        Category c = new Category();
        c.id = id;
        c.parentId = parentId;
        c.code = "c" + id;
        c.name = "类目" + id;
        c.level = level;
        c.sort = 0;
        c.status = status;
        c.createdAt = NOW;
        c.updatedAt = NOW;
        return c;
    }

    @Test
    void createBuildsThreeLevelTreeAndRejectsFourthLevel() {
        Category root = category(1L, null, 1, "ENABLED");
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(root));
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(category(2L, 1L, 2, "ENABLED")));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category(3L, 2L, 3, "ENABLED")));
        when(categoryRepository.existsByCode(any())).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> l1 = service.create(new CategoryService.CategoryRequest(null, "women", "女装", 0));
        assertEquals(1, l1.get("level"));
        assertNull(l1.get("parentId"));

        Map<String, Object> l2 = service.create(new CategoryService.CategoryRequest("1", "dress", "连衣裙", 0));
        assertEquals(2, l2.get("level"));
        assertEquals("1", l2.get("parentId"));

        Map<String, Object> l3 = service.create(new CategoryService.CategoryRequest("2", "long", "长裙", 0));
        assertEquals(3, l3.get("level"));

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest("3", "deep", "四级", 0)));
        assertTrue(ex.getMessage().contains("3级"));
        verify(auditPort, org.mockito.Mockito.times(3)).record(any(AuditCommand.class));
    }

    @Test
    void createValidatesInputAndParentExistence() {
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category(1L, null, 1, "ENABLED")));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, null, "名称", 0)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "bad code", "名称", 0)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "c".repeat(33), "名称", 0)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "code", " ", 0)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "code", "名称", -1)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest("-1", "code", "名称", 0)));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest("abc", "code", "名称", 0)));
        when(categoryRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class,
                () -> service.create(new CategoryService.CategoryRequest("99", "code", "名称", 0)));
    }

    @Test
    void createRejectsDuplicateCodeAndMapsUniqueViolation() {
        when(categoryRepository.existsByCode("dup")).thenReturn(true);
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "dup", "名称", 0)));

        when(categoryRepository.existsByCode("new")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class))).thenThrow(new DataIntegrityViolationException("dup"));
        assertThrows(BadRequestException.class,
                () -> service.create(new CategoryService.CategoryRequest(null, "new", "名称", 0)));
    }

    @Test
    void updateChangesFieldsAndValidates() {
        Category c = category(5L, null, 1, "ENABLED");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(c));
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(inv -> inv.getArgument(0));
        when(categoryRepository.existsByCode("other")).thenReturn(true);

        Map<String, Object> resp = service.update(5L, new CategoryService.CategoryRequest(null, "newcode", " 新名称 ", 3));
        assertEquals("newcode", resp.get("code"));
        assertEquals("新名称", resp.get("name"));
        assertEquals(3, resp.get("sort"));

        assertThrows(BadRequestException.class,
                () -> service.update(5L, new CategoryService.CategoryRequest(null, "other", null, null)));
        assertThrows(BadRequestException.class,
                () -> service.update(5L, new CategoryService.CategoryRequest(null, "bad code", null, null)));
        assertThrows(BadRequestException.class,
                () -> service.update(5L, new CategoryService.CategoryRequest(null, null, " ", null)));
        assertThrows(BadRequestException.class,
                () -> service.update(5L, new CategoryService.CategoryRequest(null, null, null, -1)));
        when(categoryRepository.findById(6L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.update(6L, new CategoryService.CategoryRequest(null, null, "x", null)));
    }

    @Test
    void updateStatusRequiresFlagAndExistingCategory() {
        Category c = category(5L, null, 1, "ENABLED");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(c));
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals("DISABLED", service.updateStatus(5L, false).get("status"));
        assertThrows(BadRequestException.class, () -> service.updateStatus(5L, null));
        when(categoryRepository.findById(6L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.updateStatus(6L, true));
    }

    @Test
    void deleteRejectsChildrenAndProducts() {
        Category c = category(5L, null, 1, "ENABLED");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(c));
        when(categoryRepository.existsByParentId(5L)).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.delete(5L));

        when(categoryRepository.existsByParentId(5L)).thenReturn(false);
        when(spuRepository.countByCategoryId(5L)).thenReturn(2L);
        assertThrows(BadRequestException.class, () -> service.delete(5L));

        when(spuRepository.countByCategoryId(5L)).thenReturn(0L);
        service.delete(5L);
        verify(categoryRepository).delete(c);
        verify(auditPort).record(any(AuditCommand.class));

        when(categoryRepository.findById(6L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.delete(6L));
    }

    @Test
    void treeBuildsEnabledHierarchyOnly() {
        Category root = category(1L, null, 1, "ENABLED");
        Category child = category(2L, 1L, 2, "ENABLED");
        Category grand = category(3L, 2L, 3, "ENABLED");
        Category orphan = category(4L, 99L, 2, "ENABLED");
        when(categoryRepository.findByStatusOrderBySortAscIdAsc("ENABLED"))
                .thenReturn(List.of(root, child, grand, orphan));

        List<Map<String, Object>> roots = service.tree();
        assertEquals(1, roots.size());
        assertEquals("1", roots.get(0).get("id"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> children = (List<Map<String, Object>>) roots.get(0).get("children");
        assertEquals(1, children.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> grandchildren = (List<Map<String, Object>>) children.get(0).get("children");
        assertEquals(1, grandchildren.size());
        assertEquals("3", grandchildren.get(0).get("id"));
    }

    @Test
    void includeDescendantsReturnsThreeLevels() {
        Category child = category(2L, 1L, 2, "ENABLED");
        Category grand = category(3L, 2L, 3, "ENABLED");
        when(categoryRepository.findByParentId(1L)).thenReturn(List.of(child));
        when(categoryRepository.findByParentId(2L)).thenReturn(List.of(grand));
        when(categoryRepository.findByParentId(3L)).thenReturn(List.of());
        assertEquals(List.of(1L, 2L, 3L), service.includeDescendants(1L));
    }

    @Test
    void lookupAndEnabledChecks() {
        Category enabled = category(5L, null, 1, "ENABLED");
        Category disabled = category(6L, null, 1, "DISABLED");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(enabled));
        when(categoryRepository.findById(6L)).thenReturn(Optional.of(disabled));
        when(categoryRepository.findById(7L)).thenReturn(Optional.empty());
        when(categoryRepository.existsById(5L)).thenReturn(true);

        assertTrue(service.exists(5L));
        assertFalse(service.exists(7L));
        assertTrue(service.existsAndEnabled(5L));
        assertFalse(service.existsAndEnabled(6L));
        assertFalse(service.existsAndEnabled(7L));
        assertEquals("类目5", service.getInfo(5L).name());
        assertNull(service.getInfo(7L));
        assertEquals(enabled, service.requireEnabled(5L));
        assertThrows(BadRequestException.class, () -> service.requireEnabled(6L));
        assertThrows(NotFoundException.class, () -> service.requireEnabled(7L));
    }

    @Test
    void adminListValidatesStatus() {
        when(categoryRepository.findAllByOrderByLevelAscSortAscIdAsc()).thenReturn(List.of(category(1L, null, 1, "ENABLED")));
        assertThrows(BadRequestException.class, () -> service.adminList("UNKNOWN"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) service.adminList(null).get("list");
        assertEquals(1, list.size());
    }
}
