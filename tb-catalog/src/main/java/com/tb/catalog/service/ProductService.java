package com.tb.catalog.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.catalog.api.AttributeDef;
import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SkuSpecInfo;
import com.tb.catalog.api.SpuAttrInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.domain.Sku;
import com.tb.catalog.domain.SkuSpec;
import com.tb.catalog.domain.Spu;
import com.tb.catalog.domain.SpuAttributeValue;
import com.tb.catalog.repository.SkuRepository;
import com.tb.catalog.repository.SkuSpecRepository;
import com.tb.catalog.repository.SpuAttributeValueRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ProductService {
    public static final long MAX_SKU_PRICE = 99_999_999L;
    private final SpuRepository spuRepository;
    private final SkuRepository skuRepository;
    private final SkuSpecRepository skuSpecRepository;
    private final SpuAttributeValueRepository spuAttributeValueRepository;
    private final CategoryService categoryService;
    private final AttributeService attributeService;
    private final ShopService shopService;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ProductService(SpuRepository spuRepository, SkuRepository skuRepository,
                          SkuSpecRepository skuSpecRepository, SpuAttributeValueRepository spuAttributeValueRepository,
                          CategoryService categoryService, AttributeService attributeService, ShopService shopService,
                          SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.spuRepository = spuRepository;
        this.skuRepository = skuRepository;
        this.skuSpecRepository = skuSpecRepository;
        this.spuAttributeValueRepository = spuAttributeValueRepository;
        this.categoryService = categoryService;
        this.attributeService = attributeService;
        this.shopService = shopService;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    public record AttributeValueRequest(String attributeId, String value) {}
    public record SpecRequest(String attributeId, String value) {}
    public record SkuRequest(String skuId, Long price, Integer stock, List<SpecRequest> specs) {}
    public record ProductRequest(String categoryId, String title, List<String> images,
                                 List<AttributeValueRequest> attributes, List<SkuRequest> skus) {}

    @Transactional
    public Map<String, Object> create(long userId, ProductRequest req) {
        Shop shop = shopService.requireActiveByOwner(userId);
        Validated v = validate(req, null);
        Instant now = timeProvider.now();
        Spu spu = new Spu();
        spu.id = idGenerator.nextId();
        spu.shopId = shop.id;
        spu.categoryId = v.categoryId;
        spu.title = v.title;
        spu.images = v.imagesJson;
        spu.status = "DRAFT";
        spu.soldCount = 0;
        spu.createdAt = now;
        spu.updatedAt = now;
        spuRepository.saveAndFlush(spu);
        saveAttributes(spu.id, v);
        saveSkus(spu, v, null);
        return detailMap(spu);
    }

    @Transactional
    public Map<String, Object> update(long userId, long spuId, ProductRequest req) {
        shopService.requireActiveByOwner(userId);
        Spu spu = spuRepository.findById(spuId).orElseThrow(() -> new NotFoundException("商品不存在"));
        if (shopService.getOwnerId(spu.shopId) != userId) throw new ForbiddenException("无权操作该商品");
        if ("ON_SALE".equals(spu.status)) throw new InvalidStateException("上架商品不可编辑");
        if (!"DRAFT".equals(spu.status) && !"OFF_SALE".equals(spu.status)) {
            throw new InvalidStateException("当前状态不可编辑");
        }
        Validated v = validate(req, spu);
        Instant now = timeProvider.now();
        spu.categoryId = v.categoryId;
        spu.title = v.title;
        spu.images = v.imagesJson;
        spu.updatedAt = now;
        try {
            spuRepository.saveAndFlush(spu);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("商品数据冲突");
        }
        spuAttributeValueRepository.deleteBySpuId(spu.id);
        spuAttributeValueRepository.flush();
        saveAttributes(spu.id, v);
        saveSkus(spu, v, spu.id);
        return detailMap(spu);
    }

    public Map<String, Object> merchantDetail(long userId, long spuId) {
        shopService.requireActiveByOwner(userId);
        Spu spu = spuRepository.findById(spuId).orElseThrow(() -> new NotFoundException("商品不存在"));
        if (shopService.getOwnerId(spu.shopId) != userId) throw new ForbiddenException("无权访问该商品");
        return detailMap(spu);
    }

    public PageResult<Map<String, Object>> merchantList(long userId, String status, int page, int size) {
        Shop shop = shopService.requireActiveByOwner(userId);
        if (status != null && !status.isBlank() && !Set.of("DRAFT", "ON_SALE", "OFF_SALE").contains(status)) {
            throw new BadRequestException("商品状态参数非法");
        }
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "updatedAt", "id"));
        Page<Spu> result = (status == null || status.isBlank())
                ? spuRepository.findByShopId(shop.id, pr)
                : spuRepository.findByShopIdAndStatus(shop.id, status, pr);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Spu spu : result.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("spuId", Long.toString(spu.id));
            m.put("title", spu.title);
            m.put("categoryId", Long.toString(spu.categoryId));
            m.put("status", spu.status);
            m.put("images", parseImages(spu.images));
            m.put("soldCount", spu.soldCount);
            m.put("updatedAt", spu.updatedAt);
            list.add(m);
        }
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    @Transactional
    public Map<String, Object> onSale(long userId, long spuId) {
        shopService.requireActiveByOwner(userId);
        Spu spu = spuRepository.findById(spuId).orElseThrow(() -> new NotFoundException("商品不存在"));
        if (shopService.getOwnerId(spu.shopId) != userId) throw new ForbiddenException("无权操作该商品");
        if (!"DRAFT".equals(spu.status) && !"OFF_SALE".equals(spu.status)) {
            throw new InvalidStateException("当前状态不可上架");
        }
        categoryService.requireEnabled(spu.categoryId);
        validateForOnSale(spu);
        Instant now = timeProvider.now();
        int updated = spuRepository.onSale(spu.id, now);
        if (updated == 0) throw new InvalidStateException("商品状态已变化，请重试");
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("spuId", Long.toString(spu.id));
        resp.put("status", "ON_SALE");
        resp.put("onSaleAt", now);
        return resp;
    }

    @Transactional
    public Map<String, Object> offSale(long userId, long spuId) {
        shopService.requireActiveByOwner(userId);
        Spu spu = spuRepository.findById(spuId).orElseThrow(() -> new NotFoundException("商品不存在"));
        if (shopService.getOwnerId(spu.shopId) != userId) throw new ForbiddenException("无权操作该商品");
        if (!"ON_SALE".equals(spu.status)) throw new InvalidStateException("当前状态不可下架");
        Instant now = timeProvider.now();
        int updated = spuRepository.offSale(spu.id, now);
        if (updated == 0) throw new InvalidStateException("商品状态已变化，请重试");
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("spuId", Long.toString(spu.id));
        resp.put("status", "OFF_SALE");
        resp.put("offSaleAt", now);
        return resp;
    }

    public SpuInfo getSpu(long spuId) {
        Spu s = spuRepository.findById(spuId).orElse(null);
        if (s == null) return null;
        return new SpuInfo(s.id, s.shopId, s.categoryId, s.title, s.images, s.status, s.soldCount == null ? 0 : s.soldCount, s.onSaleAt);
    }

    public SkuInfo getSku(long skuId) {
        Sku s = skuRepository.findById(skuId).orElse(null);
        if (s == null) return null;
        return new SkuInfo(s.id, s.spuId, s.price, s.stock, s.locked, s.sold);
    }

    public List<SkuInfo> getSkusBySpu(long spuId) {
        List<SkuInfo> out = new ArrayList<>();
        for (Sku s : skuRepository.findBySpuIdOrderByIdAsc(spuId)) {
            out.add(new SkuInfo(s.id, s.spuId, s.price, s.stock, s.locked, s.sold));
        }
        return out;
    }

    public List<SkuSpecInfo> getSkuSpecs(long skuId) {
        List<SkuSpec> specs = skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(skuId);
        List<SkuSpecInfo> out = new ArrayList<>();
        for (SkuSpec sp : specs) {
            String name = attributeService.template(skuCategoryId(skuId)).stream()
                    .filter(a -> a.id() == sp.attributeId).map(AttributeDef::name).findFirst().orElse("");
            out.add(new SkuSpecInfo(sp.attributeId, name, sp.specValue, sp.sort));
        }
        return out;
    }

    public List<SpuAttrInfo> getSpuAttributes(long spuId) {
        List<SpuAttrInfo> out = new ArrayList<>();
        for (SpuAttributeValue v : spuAttributeValueRepository.findBySpuId(spuId)) {
            out.add(new SpuAttrInfo(v.attributeId, v.attributeName, v.valueText));
        }
        return out;
    }

    public String specText(long skuId) {
        List<SkuSpecInfo> specs = new ArrayList<>(getSkuSpecs(skuId));
        specs.sort(Comparator.comparing(SkuSpecInfo::name));
        StringBuilder sb = new StringBuilder();
        for (SkuSpecInfo s : specs) {
            if (sb.length() > 0) sb.append(";");
            sb.append(s.name()).append(":").append(s.value());
        }
        return sb.toString();
    }

    public long minPrice(long spuId) {
        return skuRepository.findBySpuId(spuId).stream().mapToLong(s -> s.price).min().orElse(0L);
    }

    public long maxPrice(long spuId) {
        return skuRepository.findBySpuId(spuId).stream().mapToLong(s -> s.price).max().orElse(0L);
    }

    public List<String> parseImages(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private long skuCategoryId(long skuId) {
        Sku s = skuRepository.findById(skuId).orElse(null);
        if (s == null) return 0;
        return spuRepository.findById(s.spuId).map(sp -> sp.categoryId).orElse(0L);
    }

    private static class Validated {
        long categoryId;
        String title;
        List<String> images;
        String imagesJson;
        List<AttributeValueRequest> attributes;
        List<SkuRequest> skus;
        Map<Long, AttributeDef> template;
    }

    private Validated validate(ProductRequest req, Spu existing) {
        if (req == null) throw new BadRequestException("请求体不能为空");
        long categoryId = parseId(req.categoryId(), "类目ID格式不正确");
        categoryService.requireEnabled(categoryId);
        Validated v = new Validated();
        v.categoryId = categoryId;
        v.title = req.title() == null ? "" : req.title().trim();
        if (v.title.length() > 120) throw new BadRequestException("标题不能超过120个字符");
        List<String> images = req.images() == null ? List.of() : req.images();
        if (images.size() > 9) throw new BadRequestException("图片不能超过9张");
        for (String img : images) {
            if (img == null || img.isBlank() || img.length() > 500 || !img.matches("^https?://\\S+$")) {
                throw new BadRequestException("图片URL不合法");
            }
        }
        v.images = images;
        try {
            v.imagesJson = objectMapper.writeValueAsString(images);
        } catch (Exception e) {
            throw new BadRequestException("图片数据不合法");
        }
        v.template = new HashMap<>();
        for (AttributeDef d : attributeService.template(categoryId)) v.template.put(d.id(), d);
        List<AttributeValueRequest> attrs = req.attributes() == null ? List.of() : req.attributes();
        Set<Long> seenAttr = new HashSet<>();
        for (AttributeValueRequest a : attrs) {
            long attrId = parseId(a.attributeId(), "属性ID格式不正确");
            AttributeDef def = v.template.get(attrId);
            if (def == null) throw new BadRequestException("属性不属于该类目模板");
            if (def.spec()) throw new BadRequestException("规格属性请通过SKU提交");
            if (!seenAttr.add(attrId)) throw new BadRequestException("属性不能重复");
            String value = a.value() == null ? "" : a.value().trim();
            if (value.isEmpty() || value.length() > 200) throw new BadRequestException("属性值需为1-200个字符");
            if ("SELECT".equals(def.type()) && !def.hasOption(value)) {
                throw new BadRequestException("属性值不在可选值内: " + def.name());
            }
        }
        v.attributes = attrs;
        List<SkuRequest> skus = req.skus() == null ? List.of() : req.skus();
        Set<String> signatures = new HashSet<>();
        for (SkuRequest s : skus) {
            if (s.price() == null || s.price() < 0) throw new BadRequestException("SKU价格不能为负");
            if (s.price() > MAX_SKU_PRICE) throw new BadRequestException("SKU价格不能超过99999999分");
            if (s.stock() == null || s.stock() < 0) throw new BadRequestException("SKU库存不能为负");
            List<SpecRequest> specs = s.specs() == null ? List.of() : s.specs();
            Set<Long> specAttrs = new HashSet<>();
            for (SpecRequest sp : specs) {
                long attrId = parseId(sp.attributeId(), "规格属性ID格式不正确");
                AttributeDef def = v.template.get(attrId);
                if (def == null) throw new BadRequestException("规格属性不属于该类目模板");
                if (!def.spec()) throw new BadRequestException("属性不是规格属性: " + def.name());
                if (!specAttrs.add(attrId)) throw new BadRequestException("SKU规格属性不能重复");
                String value = sp.value() == null ? "" : sp.value().trim();
                if (value.isEmpty() || !def.hasOption(value)) {
                    throw new BadRequestException("规格值不在可选值内: " + def.name());
                }
            }
            String sig = signature(specs);
            if (!signatures.add(sig)) throw new BadRequestException("SKU规格组合重复");
        }
        v.skus = skus;
        return v;
    }

    private String signature(List<SpecRequest> specs) {
        if (specs == null || specs.isEmpty()) return "";
        List<String> parts = new ArrayList<>();
        for (SpecRequest sp : specs) {
            parts.add(parseId(sp.attributeId(), "规格属性ID格式不正确") + ":" + sp.value().trim());
        }
        parts.sort(Comparator.comparingLong(p -> Long.parseLong(p.substring(0, p.indexOf(':')))));
        return String.join("|", parts);
    }

    private void validateForOnSale(Spu spu) {
        String title = spu.title == null ? "" : spu.title.trim();
        if (title.isEmpty() || title.length() > 60) throw new BadRequestException("标题需为1-60个字符");
        List<String> images = parseImages(spu.images);
        if (images.isEmpty() || images.size() > 9) throw new BadRequestException("上架商品至少需要1张图片");
        List<Sku> skus = skuRepository.findBySpuId(spu.id);
        if (skus.isEmpty()) throw new BadRequestException("上架商品至少需要1个SKU");
        for (Sku sku : skus) {
            if (sku.price == null || sku.price <= 0) throw new BadRequestException("SKU价格必须大于0");
            if (sku.price > MAX_SKU_PRICE) throw new BadRequestException("SKU价格不能超过99999999分");
            if (sku.stock == null || sku.stock < 0) throw new BadRequestException("SKU库存不能为负");
        }
        List<AttributeDef> template = attributeService.template(spu.categoryId);
        Map<Long, String> values = new HashMap<>();
        for (SpuAttributeValue v : spuAttributeValueRepository.findBySpuId(spu.id)) {
            values.put(v.attributeId, v.valueText);
        }
        Map<Long, AttributeDef> templateById = new HashMap<>();
        for (AttributeDef def : template) {
            templateById.put(def.id(), def);
            if (def.spec()) continue;
            String value = values.get(def.id());
            if (def.required() && (value == null || value.isBlank())) {
                throw new BadRequestException("缺少必填属性: " + def.name());
            }
            if (value != null && "SELECT".equals(def.type()) && !def.hasOption(value)) {
                throw new BadRequestException("属性值不合法: " + def.name());
            }
        }
        for (Sku sku : skus) {
            for (SkuSpec spec : skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(sku.id)) {
                AttributeDef def = templateById.get(spec.attributeId);
                if (def == null || !def.spec() || !def.hasOption(spec.specValue)) {
                    throw new BadRequestException("SKU规格值不合法");
                }
            }
        }
    }

    private void saveAttributes(long spuId, Validated v) {
        for (AttributeValueRequest a : v.attributes) {
            long attrId = parseId(a.attributeId(), "属性ID格式不正确");
            AttributeDef def = v.template.get(attrId);
            SpuAttributeValue val = new SpuAttributeValue();
            val.id = idGenerator.nextId();
            val.spuId = spuId;
            val.attributeId = attrId;
            val.attributeName = def == null ? "" : def.name();
            val.valueText = a.value().trim();
            spuAttributeValueRepository.save(val);
        }
        spuAttributeValueRepository.flush();
    }

    private void saveSkus(Spu spu, Validated v, Long existingSpuId) {
        List<Sku> existing = existingSpuId == null ? List.of() : skuRepository.findBySpuId(existingSpuId);
        Map<Long, Sku> existingById = new HashMap<>();
        for (Sku s : existing) existingById.put(s.id, s);
        Set<Long> kept = new HashSet<>();
        Instant now = timeProvider.now();
        // 先为已有 SKU 写入临时签名并 flush，避免交换/调整规格时中间态触发 uk_sku_spec 唯一约束冲突
        for (Sku old : existing) {
            old.specSignature = "#tmp#" + old.id;
            old.updatedAt = now;
            skuRepository.saveAndFlush(old);
        }
        for (SkuRequest req : v.skus) {
            Sku sku;
            if (req.skuId() != null && !req.skuId().isBlank()) {
                long skuId = parseId(req.skuId(), "SKU ID格式不正确");
                sku = existingById.get(skuId);
                if (sku == null) throw new BadRequestException("SKU不属于该商品");
                if (req.stock() < sku.locked + sku.sold) throw new BadRequestException("SKU库存不能低于已预占与已售数量");
                kept.add(skuId);
                sku.price = req.price();
                sku.stock = req.stock();
                sku.specSignature = signature(req.specs());
                sku.updatedAt = now;
                try {
                    skuRepository.save(sku);
                    skuSpecRepository.deleteBySkuId(skuId);
                    skuSpecRepository.flush();
                } catch (DataIntegrityViolationException e) {
                    throw new BadRequestException("SKU规格组合重复");
                }
            } else {
                if (existingSpuId != null && req.skuId() != null) throw new BadRequestException("SKU ID格式不正确");
                sku = new Sku();
                sku.id = idGenerator.nextId();
                sku.spuId = spu.id;
                sku.specSignature = signature(req.specs());
                sku.price = req.price();
                sku.stock = req.stock();
                sku.locked = 0;
                sku.sold = 0;
                sku.createdAt = now;
                sku.updatedAt = now;
                try {
                    skuRepository.saveAndFlush(sku);
                } catch (DataIntegrityViolationException e) {
                    throw new BadRequestException("SKU规格组合重复");
                }
            }
            List<SpecRequest> specs = req.specs() == null ? List.of() : req.specs();
            for (SpecRequest sp : specs) {
                long attrId = parseId(sp.attributeId(), "规格属性ID格式不正确");
                AttributeDef def = v.template.get(attrId);
                SkuSpec ss = new SkuSpec();
                ss.id = idGenerator.nextId();
                ss.skuId = sku.id;
                ss.attributeId = attrId;
                ss.specValue = sp.value().trim();
                ss.sort = def == null ? 0 : def.sort();
                skuSpecRepository.save(ss);
            }
            skuSpecRepository.flush();
        }
        for (Sku old : existing) {
            if (!kept.contains(old.id)) {
                if (old.locked + old.sold > 0) throw new BadRequestException("已产生库存占用的SKU不可删除");
                skuSpecRepository.deleteBySkuId(old.id);
                skuSpecRepository.flush();
                skuRepository.delete(old);
            }
        }
        skuRepository.flush();
    }

    private Map<String, Object> detailMap(Spu spu) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("spuId", Long.toString(spu.id));
        m.put("shopId", Long.toString(spu.shopId));
        m.put("categoryId", Long.toString(spu.categoryId));
        m.put("title", spu.title);
        m.put("images", parseImages(spu.images));
        m.put("status", spu.status);
        m.put("soldCount", spu.soldCount);
        m.put("onSaleAt", spu.onSaleAt);
        m.put("offSaleAt", spu.offSaleAt);
        m.put("createdAt", spu.createdAt);
        m.put("updatedAt", spu.updatedAt);
        List<Map<String, Object>> attrs = new ArrayList<>();
        for (SpuAttrInfo a : getSpuAttributes(spu.id)) {
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("attributeId", Long.toString(a.attributeId()));
            am.put("name", a.name());
            am.put("value", a.value());
            attrs.add(am);
        }
        m.put("attributes", attrs);
        List<Map<String, Object>> skus = new ArrayList<>();
        for (Sku s : skuRepository.findBySpuIdOrderByIdAsc(spu.id)) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("skuId", Long.toString(s.id));
            sm.put("price", s.price);
            sm.put("stock", s.stock);
            sm.put("locked", s.locked);
            sm.put("sold", s.sold);
            List<Map<String, Object>> specs = new ArrayList<>();
            for (SkuSpecInfo sp : getSkuSpecs(s.id)) {
                Map<String, Object> spm = new LinkedHashMap<>();
                spm.put("attributeId", Long.toString(sp.attributeId()));
                spm.put("name", sp.name());
                spm.put("value", sp.value());
                specs.add(spm);
            }
            sm.put("specs", specs);
            skus.add(sm);
        }
        m.put("skus", skus);
        return m;
    }

    private long parseId(String value, String message) {
        if (value == null || value.isBlank()) throw new BadRequestException(message);
        try {
            long id = Long.parseLong(value.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException(message);
        }
    }
}
