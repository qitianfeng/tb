package com.tb.catalog.service;

import com.tb.catalog.api.AttributeDef;
import com.tb.catalog.api.OptionDef;
import com.tb.catalog.domain.CategoryAttribute;
import com.tb.catalog.domain.CategoryAttributeOption;
import com.tb.catalog.repository.CategoryAttributeOptionRepository;
import com.tb.catalog.repository.CategoryAttributeRepository;
import com.tb.catalog.repository.CategoryRepository;
import com.tb.common.contract.AuditCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AttributeService {
    private final CategoryRepository categoryRepository;
    private final CategoryAttributeRepository attributeRepository;
    private final CategoryAttributeOptionRepository optionRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectProvider<AuditPort> auditPort;

    public AttributeService(CategoryRepository categoryRepository, CategoryAttributeRepository attributeRepository,
                            CategoryAttributeOptionRepository optionRepository, SnowflakeIdGenerator idGenerator,
                            TimeProvider timeProvider, ObjectProvider<AuditPort> auditPort) {
        this.categoryRepository = categoryRepository;
        this.attributeRepository = attributeRepository;
        this.optionRepository = optionRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.auditPort = auditPort;
    }

    public record OptionRequest(String value, Integer sort) {}
    public record AttributeRequest(String name, String type, Boolean required, Boolean spec, Integer sort, List<OptionRequest> options) {}

    public List<Map<String, Object>> list(long categoryId) {
        if (!categoryRepository.existsById(categoryId)) throw new NotFoundException("类目不存在");
        List<Map<String, Object>> out = new ArrayList<>();
        for (CategoryAttribute a : attributeRepository.findByCategoryIdOrderBySortAscIdAsc(categoryId)) {
            out.add(toMap(a));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> create(long categoryId, AttributeRequest req) {
        if (!categoryRepository.existsById(categoryId)) throw new NotFoundException("类目不存在");
        validate(categoryId, null, req);
        Instant now = timeProvider.now();
        CategoryAttribute a = new CategoryAttribute();
        a.id = idGenerator.nextId();
        a.categoryId = categoryId;
        a.name = req.name().trim();
        a.type = req.type();
        a.required = Boolean.TRUE.equals(req.required());
        a.spec = Boolean.TRUE.equals(req.spec());
        a.sort = req.sort() == null ? 0 : req.sort();
        a.createdAt = now;
        a.updatedAt = now;
        attributeRepository.saveAndFlush(a);
        saveOptions(a.id, req.options());
        audit("ATTRIBUTE_CREATE", a.id);
        return toMap(a);
    }

    @Transactional
    public Map<String, Object> update(long categoryId, long attrId, AttributeRequest req) {
        if (!categoryRepository.existsById(categoryId)) throw new NotFoundException("类目不存在");
        CategoryAttribute a = attributeRepository.findByIdAndCategoryId(attrId, categoryId)
                .orElseThrow(() -> new NotFoundException("属性不存在"));
        validate(categoryId, attrId, req);
        a.name = req.name().trim();
        a.type = req.type();
        a.required = Boolean.TRUE.equals(req.required());
        a.spec = Boolean.TRUE.equals(req.spec());
        a.sort = req.sort() == null ? 0 : req.sort();
        a.updatedAt = timeProvider.now();
        attributeRepository.saveAndFlush(a);
        optionRepository.deleteByAttributeId(attrId);
        optionRepository.flush();
        saveOptions(attrId, req.options());
        audit("ATTRIBUTE_UPDATE", a.id);
        return toMap(a);
    }

    @Transactional
    public void delete(long categoryId, long attrId) {
        if (!categoryRepository.existsById(categoryId)) throw new NotFoundException("类目不存在");
        CategoryAttribute a = attributeRepository.findByIdAndCategoryId(attrId, categoryId)
                .orElseThrow(() -> new NotFoundException("属性不存在"));
        optionRepository.deleteByAttributeId(attrId);
        optionRepository.flush();
        attributeRepository.delete(a);
        audit("ATTRIBUTE_DELETE", attrId);
    }

    public List<AttributeDef> template(long categoryId) {
        List<AttributeDef> out = new ArrayList<>();
        for (CategoryAttribute a : attributeRepository.findByCategoryIdOrderBySortAscIdAsc(categoryId)) {
            List<OptionDef> opts = new ArrayList<>();
            for (CategoryAttributeOption o : optionRepository.findByAttributeIdOrderBySortAscIdAsc(a.id)) {
                opts.add(new OptionDef(o.id, o.value, o.sort));
            }
            out.add(new AttributeDef(a.id, a.name, a.type, Boolean.TRUE.equals(a.required),
                    Boolean.TRUE.equals(a.spec), a.sort, opts));
        }
        return out;
    }

    private void validate(long categoryId, Long attrId, AttributeRequest req) {
        if (req == null) throw new BadRequestException("请求体不能为空");
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 30) throw new BadRequestException("属性名需为1-30个字符");
        if (attributeRepository.existsByCategoryIdAndName(categoryId, name)) {
            if (attrId == null) throw new BadRequestException("属性名已存在");
            CategoryAttribute existing = attributeRepository.findByCategoryIdAndName(categoryId, name).orElse(null);
            if (existing != null && !existing.id.equals(attrId)) throw new BadRequestException("属性名已存在");
        }
        String type = req.type();
        if (!"TEXT".equals(type) && !"SELECT".equals(type)) throw new BadRequestException("属性类型非法");
        boolean spec = Boolean.TRUE.equals(req.spec());
        if (spec && !"SELECT".equals(type)) throw new BadRequestException("规格属性必须为SELECT类型");
        if (req.sort() != null && req.sort() < 0) throw new BadRequestException("排序值不能为负");
        List<OptionRequest> options = req.options() == null ? List.of() : req.options();
        if ("TEXT".equals(type) && !options.isEmpty()) throw new BadRequestException("TEXT属性不能带可选值");
        if (("SELECT".equals(type) || spec) && options.isEmpty()) throw new BadRequestException("SELECT属性至少需要1个可选值");
        Set<String> seen = new HashSet<>();
        for (OptionRequest o : options) {
            String v = o.value() == null ? "" : o.value().trim();
            if (v.isEmpty() || v.length() > 50) throw new BadRequestException("可选值需为1-50个字符");
            if (!seen.add(v)) throw new BadRequestException("可选值不能重复");
            if (o.sort() != null && o.sort() < 0) throw new BadRequestException("排序值不能为负");
        }
    }

    private void saveOptions(long attrId, List<OptionRequest> options) {
        saveOptionsWithId(attrId, options);
    }

    private void saveOptionsWithId(long attrId, List<OptionRequest> options) {
        if (options == null) return;
        for (OptionRequest o : options) {
            CategoryAttributeOption opt = new CategoryAttributeOption();
            opt.id = idGenerator.nextId();
            opt.attributeId = attrId;
            opt.value = o.value().trim();
            opt.sort = o.sort() == null ? 0 : o.sort();
            optionRepository.save(opt);
        }
        optionRepository.flush();
    }

    private void audit(String action, long id) {
        AuditPort ap = auditPort.getIfAvailable();
        if (ap != null) ap.record(new AuditCommand(0L, "PLATFORM_ADMIN", action, "ATTRIBUTE", Long.toString(id), "SUCCESS", "{}"));
    }

    private Map<String, Object> toMap(CategoryAttribute a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", Long.toString(a.id));
        m.put("name", a.name);
        m.put("type", a.type);
        m.put("required", Boolean.TRUE.equals(a.required));
        m.put("spec", Boolean.TRUE.equals(a.spec));
        m.put("sort", a.sort);
        List<Map<String, Object>> opts = new ArrayList<>();
        for (CategoryAttributeOption o : optionRepository.findByAttributeIdOrderBySortAscIdAsc(a.id)) {
            Map<String, Object> om = new LinkedHashMap<>();
            om.put("id", Long.toString(o.id));
            om.put("value", o.value);
            om.put("sort", o.sort);
            opts.add(om);
        }
        m.put("options", opts);
        return m;
    }
}
