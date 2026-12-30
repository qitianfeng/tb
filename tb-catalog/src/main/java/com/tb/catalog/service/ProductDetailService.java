package com.tb.catalog.service;

import com.tb.catalog.api.CategoryInfo;
import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SkuSpecInfo;
import com.tb.catalog.api.SpuAttrInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.repository.SkuSpecRepository;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ProductDetailService {
    private final ProductService productService;
    private final CategoryService categoryService;
    private final AttributeService attributeService;
    private final ShopService shopService;

    public ProductDetailService(ProductService productService, CategoryService categoryService,
                                AttributeService attributeService, ShopService shopService) {
        this.productService = productService;
        this.categoryService = categoryService;
        this.attributeService = attributeService;
        this.shopService = shopService;
    }

    public Map<String, Object> detail(String spuIdText) {
        long spuId = parseId(spuIdText);
        SpuInfo spu = productService.getSpu(spuId);
        if (spu == null || !"ON_SALE".equals(spu.status())) throw new NotFoundException("商品不存在或已下架");
        Shop shop = shopService.getById(spu.shopId());
        if (shop == null || !"ACTIVE".equals(shop.status)) throw new NotFoundException("商品不存在或已下架");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("spuId", Long.toString(spu.spuId()));
        m.put("title", spu.title());
        m.put("images", productService.parseImages(spu.imagesJson()));
        CategoryInfo category = categoryService.getInfo(spu.categoryId());
        Map<String, Object> cm = new LinkedHashMap<>();
        cm.put("id", Long.toString(spu.categoryId()));
        cm.put("name", category == null ? "" : category.name());
        m.put("category", cm);
        List<Map<String, Object>> attrs = new ArrayList<>();
        for (SpuAttrInfo a : productService.getSpuAttributes(spu.spuId())) {
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("attributeId", Long.toString(a.attributeId()));
            am.put("name", a.name());
            am.put("value", a.value());
            attrs.add(am);
        }
        m.put("attributes", attrs);
        Map<String, Object> sh = new LinkedHashMap<>();
        sh.put("shopId", Long.toString(shop.id));
        sh.put("name", shop.shopName);
        sh.put("shippingFee", shop.shippingFee);
        m.put("shop", sh);
        List<Map<String, Object>> skus = new ArrayList<>();
        for (SkuInfo s : productService.getSkusBySpu(spu.spuId())) {
            skus.add(skuMap(s));
        }
        m.put("skus", skus);
        m.put("onSaleAt", spu.onSaleAt());
        return m;
    }

    public Map<String, Object> skuBySpecs(String spuIdText, String specsText) {
        long spuId = parseId(spuIdText);
        SpuInfo spu = productService.getSpu(spuId);
        if (spu == null || !"ON_SALE".equals(spu.status())) throw new NotFoundException("商品不存在或已下架");
        Shop shop = shopService.getById(spu.shopId());
        if (shop == null || !"ACTIVE".equals(shop.status)) throw new NotFoundException("商品不存在或已下架");
        Map<String, String> wanted = parseSpecs(specsText);
        List<com.tb.catalog.api.AttributeDef> template = attributeService.template(spu.categoryId());
        Map<String, com.tb.catalog.api.AttributeDef> byName = new HashMap<>();
        for (com.tb.catalog.api.AttributeDef d : template) byName.put(d.name(), d);
        Map<Long, String> wantedByAttr = new HashMap<>();
        for (Map.Entry<String, String> e : wanted.entrySet()) {
            com.tb.catalog.api.AttributeDef d = byName.get(e.getKey());
            if (d == null || !d.spec()) throw new NotFoundException("规格组合不存在");
            if (!d.hasOption(e.getValue())) throw new NotFoundException("规格组合不存在");
            wantedByAttr.put(d.id(), e.getValue());
        }
        for (SkuInfo s : productService.getSkusBySpu(spu.spuId())) {
            List<SkuSpecInfo> specs = productService.getSkuSpecs(s.skuId());
            if (specs.size() != wantedByAttr.size()) continue;
            boolean match = true;
            for (SkuSpecInfo sp : specs) {
                if (!sp.value().equals(wantedByAttr.get(sp.attributeId()))) {
                    match = false;
                    break;
                }
            }
            if (match) return skuMap(s);
        }
        throw new NotFoundException("规格组合不存在");
    }

    private Map<String, Object> skuMap(SkuInfo s) {
        Map<String, Object> sm = new LinkedHashMap<>();
        sm.put("skuId", Long.toString(s.skuId()));
        List<Map<String, Object>> specs = new ArrayList<>();
        for (SkuSpecInfo sp : productService.getSkuSpecs(s.skuId())) {
            Map<String, Object> spm = new LinkedHashMap<>();
            spm.put("attributeId", Long.toString(sp.attributeId()));
            spm.put("name", sp.name());
            spm.put("value", sp.value());
            specs.add(spm);
        }
        sm.put("specs", specs);
        sm.put("price", s.price());
        int available = s.availableStock();
        sm.put("availableStock", available);
        sm.put("available", available > 0);
        return sm;
    }

    private Map<String, String> parseSpecs(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        if (text == null || text.isBlank()) return map;
        Set<String> seen = new HashSet<>();
        for (String part : text.split(",", -1)) {
            String p = part.trim();
            if (p.isEmpty()) throw new BadRequestException("规格参数格式不正确");
            int idx = p.indexOf(':');
            if (idx <= 0 || idx == p.length() - 1) throw new BadRequestException("规格参数格式不正确");
            String name = p.substring(0, idx).trim();
            String value = p.substring(idx + 1).trim();
            if (name.isEmpty() || value.isEmpty()) throw new BadRequestException("规格参数格式不正确");
            if (!seen.add(name)) throw new BadRequestException("规格名称不能重复");
            map.put(name, value);
        }
        return map;
    }

    private long parseId(String text) {
        if (text == null || text.isBlank()) throw new BadRequestException("商品ID格式不正确");
        try {
            long id = Long.parseLong(text.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException("商品ID格式不正确");
        }
    }
}
