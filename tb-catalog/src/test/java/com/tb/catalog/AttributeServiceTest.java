package com.tb.catalog;

import com.tb.catalog.api.AttributeDef;
import com.tb.catalog.domain.CategoryAttribute;
import com.tb.catalog.domain.CategoryAttributeOption;
import com.tb.catalog.repository.CategoryAttributeOptionRepository;
import com.tb.catalog.repository.CategoryAttributeRepository;
import com.tb.catalog.repository.CategoryRepository;
import com.tb.catalog.service.AttributeService;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttributeServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private CategoryRepository categoryRepository;
    private CategoryAttributeRepository attributeRepository;
    private CategoryAttributeOptionRepository optionRepository;
    private AttributeService service;

    @BeforeEach
    void setUp() {
        categoryRepository = mock(CategoryRepository.class);
        attributeRepository = mock(CategoryAttributeRepository.class);
        optionRepository = mock(CategoryAttributeOptionRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AuditPort> auditProvider = mock(ObjectProvider.class);
        when(auditProvider.getIfAvailable()).thenReturn(null);
        service = new AttributeService(categoryRepository, attributeRepository, optionRepository,
                new SnowflakeIdGenerator(1), () -> NOW, auditProvider);
        when(categoryRepository.existsById(10L)).thenReturn(true);
        when(attributeRepository.saveAndFlush(any(CategoryAttribute.class))).thenAnswer(inv -> inv.getArgument(0));
        when(attributeRepository.existsByCategoryIdAndName(anyLong(), any())).thenReturn(false);
        when(optionRepository.findByAttributeIdOrderBySortAscIdAsc(anyLong())).thenReturn(List.of());
    }

    private static AttributeService.AttributeRequest textReq(String name) {
        return new AttributeService.AttributeRequest(name, "TEXT", false, false, 0, null);
    }

    private static AttributeService.AttributeRequest selectReq(String name, boolean spec, List<AttributeService.OptionRequest> options) {
        return new AttributeService.AttributeRequest(name, "SELECT", true, spec, 0, options);
    }

    @Test
    void createSelectAttributeSavesOptions() {
        Map<String, Object> resp = service.create(10L,
                selectReq("尺码", true, List.of(new AttributeService.OptionRequest("S", 1), new AttributeService.OptionRequest("M", 2))));
        assertEquals("SELECT", resp.get("type"));
        assertEquals(true, resp.get("spec"));
        assertEquals("尺码", resp.get("name"));
        verify(optionRepository, times(2)).save(any(CategoryAttributeOption.class));
        verify(optionRepository).flush();
    }

    @Test
    void createTextAttributeDoesNotSaveOptions() {
        Map<String, Object> resp = service.create(10L, textReq("材质"));
        assertEquals("TEXT", resp.get("type"));
        verify(optionRepository, never()).save(any());
    }

    @Test
    void createRejectsMissingCategory() {
        when(categoryRepository.existsById(99L)).thenReturn(false);
        assertThrows(NotFoundException.class, () -> service.create(99L, textReq("材质")));
    }

    @Test
    void validationRulesForAttributes() {
        assertThrows(BadRequestException.class, () -> service.create(10L, null));
        assertThrows(BadRequestException.class, () -> service.create(10L, textReq(" ")));
        assertThrows(BadRequestException.class, () -> service.create(10L, textReq("x".repeat(31))));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, new AttributeService.AttributeRequest("名", "NUMBER", false, false, 0, null)));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, new AttributeService.AttributeRequest("名", "TEXT", false, true, 0, null)));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, new AttributeService.AttributeRequest("名", "TEXT", false, false, -1, null)));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, new AttributeService.AttributeRequest("名", "TEXT", false, false, 0,
                        List.of(new AttributeService.OptionRequest("v", 0)))));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, selectReq("名", false, List.of())));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, selectReq("名", false, List.of(new AttributeService.OptionRequest(" ", 0)))));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, selectReq("名", false, List.of(new AttributeService.OptionRequest("x".repeat(51), 0)))));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, selectReq("名", false, List.of(
                        new AttributeService.OptionRequest("A", 0), new AttributeService.OptionRequest(" A ", 0)))));
        assertThrows(BadRequestException.class,
                () -> service.create(10L, selectReq("名", false, List.of(new AttributeService.OptionRequest("A", -1)))));
    }

    @Test
    void createRejectsDuplicateName() {
        when(attributeRepository.existsByCategoryIdAndName(10L, "材质")).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.create(10L, textReq("材质")));
    }

    @Test
    void updateReplacesOptions() {
        CategoryAttribute a = new CategoryAttribute();
        a.id = 5L;
        a.categoryId = 10L;
        a.name = "旧名";
        a.type = "TEXT";
        a.required = false;
        a.spec = false;
        a.sort = 0;
        when(attributeRepository.findByIdAndCategoryId(5L, 10L)).thenReturn(Optional.of(a));
        when(attributeRepository.existsByCategoryIdAndName(10L, "新名")).thenReturn(false);

        Map<String, Object> resp = service.update(10L, 5L,
                selectReq("新名", false, List.of(new AttributeService.OptionRequest("A", 0))));
        assertEquals("新名", resp.get("name"));
        verify(optionRepository).deleteByAttributeId(5L);
        verify(optionRepository, times(1)).save(any(CategoryAttributeOption.class));

        when(attributeRepository.findByIdAndCategoryId(99L, 10L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.update(10L, 99L, textReq("名")));
    }

    @Test
    void updateRejectsNameOwnedByAnotherAttribute() {
        CategoryAttribute a = new CategoryAttribute();
        a.id = 5L;
        a.categoryId = 10L;
        when(attributeRepository.findByIdAndCategoryId(5L, 10L)).thenReturn(Optional.of(a));
        when(attributeRepository.existsByCategoryIdAndName(10L, "重复")).thenReturn(true);
        CategoryAttribute other = new CategoryAttribute();
        other.id = 6L;
        when(attributeRepository.findByCategoryIdAndName(10L, "重复")).thenReturn(Optional.of(other));
        assertThrows(BadRequestException.class, () -> service.update(10L, 5L, textReq("重复")));
    }

    @Test
    void deleteRemovesOptionsAndAttribute() {
        CategoryAttribute a = new CategoryAttribute();
        a.id = 5L;
        a.categoryId = 10L;
        when(attributeRepository.findByIdAndCategoryId(5L, 10L)).thenReturn(Optional.of(a));
        service.delete(10L, 5L);
        verify(optionRepository).deleteByAttributeId(5L);
        verify(attributeRepository).delete(a);

        when(attributeRepository.findByIdAndCategoryId(6L, 10L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.delete(10L, 6L));
    }

    @Test
    void templateMapsDefinitionsAndOptions() {
        CategoryAttribute a = new CategoryAttribute();
        a.id = 5L;
        a.categoryId = 10L;
        a.name = "尺码";
        a.type = "SELECT";
        a.required = true;
        a.spec = true;
        a.sort = 2;
        CategoryAttributeOption o = new CategoryAttributeOption();
        o.id = 8L;
        o.attributeId = 5L;
        o.value = "S";
        o.sort = 1;
        when(attributeRepository.findByCategoryIdOrderBySortAscIdAsc(10L)).thenReturn(List.of(a));
        when(optionRepository.findByAttributeIdOrderBySortAscIdAsc(5L)).thenReturn(List.of(o));

        List<AttributeDef> defs = service.template(10L);
        assertEquals(1, defs.size());
        AttributeDef d = defs.get(0);
        assertEquals(5L, d.id());
        assertEquals("尺码", d.name());
        assertTrue(d.required());
        assertTrue(d.spec());
        assertEquals(1, d.options().size());
        assertTrue(d.hasOption("S"));
        assertFalse(d.hasOption("XL"));
    }

    @Test
    void listRejectsMissingCategory() {
        when(categoryRepository.existsById(99L)).thenReturn(false);
        assertThrows(NotFoundException.class, () -> service.list(99L));
        assertEquals(0, service.list(10L).size());
    }
}
