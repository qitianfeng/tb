package com.tb.catalog;

import com.tb.catalog.api.AttributeDef;
import com.tb.catalog.api.CategoryInfo;
import com.tb.catalog.api.OptionDef;
import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SkuSpecInfo;
import com.tb.catalog.api.SpuAttrInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.service.AttributeService;
import com.tb.catalog.service.CategoryService;
import com.tb.catalog.service.ProductDetailService;
import com.tb.catalog.service.ProductService;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductDetailServiceTest {
    private ProductService productService;
    private CategoryService categoryService;
    private AttributeService attributeService;
    private ShopService shopService;
    private ProductDetailService service;

    private static final SpuInfo SPU = new SpuInfo(10L, 20L, 30L, "连衣裙", "[\"http://a/1.jpg\"]",
            "ON_SALE", 5, Instant.parse("2026-12-27T12:00:00Z"));

    @BeforeEach
    void setUp() {
        productService = mock(ProductService.class);
        categoryService = mock(CategoryService.class);
        attributeService = mock(AttributeService.class);
        shopService = mock(ShopService.class);
        service = new ProductDetailService(productService, categoryService, attributeService, shopService);
    }

    private Shop activeShop() {
        Shop s = new Shop();
        s.id = 20L;
        s.ownerId = 2L;
        s.shopName = "淘淘店";
        s.shippingFee = 800L;
        s.status = "ACTIVE";
        return s;
    }

    @Test
    void detailReturnsAllProductFieldsAndAvailableStock() {
        when(productService.getSpu(10L)).thenReturn(SPU);
        when(shopService.getById(20L)).thenReturn(activeShop());
        when(productService.parseImages(SPU.imagesJson())).thenReturn(List.of("http://a/1.jpg"));
        when(categoryService.getInfo(30L)).thenReturn(new CategoryInfo(30L, 1L, "连衣裙", "ENABLED", 2));
        when(productService.getSpuAttributes(10L)).thenReturn(List.of(new SpuAttrInfo(100L, "材质", "棉")));
        SkuInfo sku = new SkuInfo(11L, 10L, 1999L, 10, 3, 2);
        when(productService.getSkusBySpu(10L)).thenReturn(List.of(sku));
        when(productService.getSkuSpecs(11L)).thenReturn(List.of(new SkuSpecInfo(101L, "尺码", "S", 0)));

        Map<String, Object> detail = service.detail("10");
        assertEquals("10", detail.get("spuId"));
        assertEquals("连衣裙", detail.get("title"));
        assertEquals(List.of("http://a/1.jpg"), detail.get("images"));
        @SuppressWarnings("unchecked")
        Map<String, Object> category = (Map<String, Object>) detail.get("category");
        assertEquals("连衣裙", category.get("name"));
        @SuppressWarnings("unchecked")
        Map<String, Object> shop = (Map<String, Object>) detail.get("shop");
        assertEquals(800L, shop.get("shippingFee"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> skus = (List<Map<String, Object>>) detail.get("skus");
        assertEquals(1, skus.size());
        assertEquals(5, skus.get(0).get("availableStock"));
        assertEquals(true, skus.get(0).get("available"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attrs = (List<Map<String, Object>>) detail.get("attributes");
        assertEquals("棉", attrs.get(0).get("value"));
    }

    @Test
    void detailRejectsInvalidIdMissingOffSaleAndInactiveShop() {
        assertThrows(BadRequestException.class, () -> service.detail(null));
        assertThrows(BadRequestException.class, () -> service.detail("0"));
        assertThrows(BadRequestException.class, () -> service.detail("abc"));

        when(productService.getSpu(10L)).thenReturn(null);
        assertThrows(NotFoundException.class, () -> service.detail("10"));

        SpuInfo offSale = new SpuInfo(10L, 20L, 30L, "t", "[]", "OFF_SALE", 0, null);
        when(productService.getSpu(10L)).thenReturn(offSale);
        assertThrows(NotFoundException.class, () -> service.detail("10"));

        when(productService.getSpu(10L)).thenReturn(SPU);
        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(NotFoundException.class, () -> service.detail("10"));

        Shop inactive = activeShop();
        inactive.status = "REJECTED";
        when(shopService.getById(20L)).thenReturn(inactive);
        assertThrows(NotFoundException.class, () -> service.detail("10"));
    }

    @Test
    void skuBySpecsMatchesTemplateOptionAndSkuSpecs() {
        when(productService.getSpu(10L)).thenReturn(SPU);
        when(shopService.getById(20L)).thenReturn(activeShop());
        AttributeDef size = new AttributeDef(101L, "尺码", "SELECT", true, true, 0,
                List.of(new OptionDef(1L, "S", 0), new OptionDef(2L, "M", 1)));
        when(attributeService.template(30L)).thenReturn(List.of(size));
        SkuInfo sku = new SkuInfo(11L, 10L, 1999L, 10, 3, 2);
        when(productService.getSkusBySpu(10L)).thenReturn(List.of(sku));
        when(productService.getSkuSpecs(11L)).thenReturn(List.of(new SkuSpecInfo(101L, "尺码", "S", 0)));

        Map<String, Object> found = service.skuBySpecs("10", "尺码:S");
        assertEquals("11", found.get("skuId"));
        assertEquals(1999L, found.get("price"));
        assertEquals(5, found.get("availableStock"));
    }

    @Test
    void skuBySpecsRejectsMalformedInputAndUnknownCombinations() {
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("0", "尺码:S"));
        when(productService.getSpu(10L)).thenReturn(SPU);
        when(shopService.getById(20L)).thenReturn(activeShop());
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("10", "bad"));
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("10", "尺码:"));
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("10", ":S"));
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("10", "尺码:S,尺码:M"));
        assertThrows(BadRequestException.class, () -> service.skuBySpecs("10", "尺码:S,,颜色:红"));
        AttributeDef size = new AttributeDef(101L, "尺码", "SELECT", true, true, 0,
                List.of(new OptionDef(1L, "S", 0)));
        AttributeDef color = new AttributeDef(102L, "颜色", "SELECT", true, true, 0,
                List.of(new OptionDef(3L, "红", 0)));
        AttributeDef material = new AttributeDef(103L, "材质", "TEXT", false, false, 0, List.of());
        when(attributeService.template(30L)).thenReturn(List.of(size, color, material));

        assertThrows(NotFoundException.class, () -> service.skuBySpecs("10", "尺码:XL"));
        assertThrows(NotFoundException.class, () -> service.skuBySpecs("10", "材质:棉"));
        assertThrows(NotFoundException.class, () -> service.skuBySpecs("10", "未知:S"));
        assertThrows(NotFoundException.class, () -> service.skuBySpecs("10", "尺码:S"));
    }

    @Test
    void skuBySpecsDoesNotMatchWhenSpecCountDiffers() {
        when(productService.getSpu(10L)).thenReturn(SPU);
        when(shopService.getById(20L)).thenReturn(activeShop());
        AttributeDef size = new AttributeDef(101L, "尺码", "SELECT", true, true, 0,
                List.of(new OptionDef(1L, "S", 0)));
        AttributeDef color = new AttributeDef(102L, "颜色", "SELECT", true, true, 0,
                List.of(new OptionDef(3L, "红", 0)));
        when(attributeService.template(30L)).thenReturn(List.of(size, color));
        SkuInfo sku = new SkuInfo(11L, 10L, 1999L, 10, 0, 0);
        when(productService.getSkusBySpu(10L)).thenReturn(List.of(sku));
        when(productService.getSkuSpecs(anyLong())).thenReturn(List.of(new SkuSpecInfo(101L, "尺码", "S", 0)));

        assertThrows(NotFoundException.class, () -> service.skuBySpecs("10", "尺码:S,颜色:红"));
    }
}
