package com.tb.catalog;

import com.tb.catalog.api.AttributeDef;
import com.tb.catalog.api.OptionDef;
import com.tb.catalog.domain.Category;
import com.tb.catalog.domain.Sku;
import com.tb.catalog.domain.SkuSpec;
import com.tb.catalog.domain.Spu;
import com.tb.catalog.domain.SpuAttributeValue;
import com.tb.catalog.repository.SkuRepository;
import com.tb.catalog.repository.SkuSpecRepository;
import com.tb.catalog.repository.SpuAttributeValueRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.catalog.service.AttributeService;
import com.tb.catalog.service.CategoryService;
import com.tb.catalog.service.ProductService;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private SpuRepository spuRepository;
    private SkuRepository skuRepository;
    private SkuSpecRepository skuSpecRepository;
    private SpuAttributeValueRepository spuAttributeValueRepository;
    private CategoryService categoryService;
    private AttributeService attributeService;
    private ShopService shopService;
    private ProductService service;

    private final AttributeDef material = new AttributeDef(100L, "材质", "TEXT", true, false, 0, List.of());
    private final AttributeDef size = new AttributeDef(101L, "尺码", "SELECT", true, true, 0,
            List.of(new OptionDef(1L, "S", 0), new OptionDef(2L, "M", 1)));
    private final AttributeDef color = new AttributeDef(102L, "颜色", "SELECT", false, false, 0,
            List.of(new OptionDef(3L, "红", 0), new OptionDef(4L, "蓝", 1)));

    @BeforeEach
    void setUp() {
        spuRepository = mock(SpuRepository.class);
        skuRepository = mock(SkuRepository.class);
        skuSpecRepository = mock(SkuSpecRepository.class);
        spuAttributeValueRepository = mock(SpuAttributeValueRepository.class);
        categoryService = mock(CategoryService.class);
        attributeService = mock(AttributeService.class);
        shopService = mock(ShopService.class);
        service = new ProductService(spuRepository, skuRepository, skuSpecRepository,
                spuAttributeValueRepository, categoryService, attributeService, shopService,
                new SnowflakeIdGenerator(1), () -> NOW);

        Shop shop = new Shop();
        shop.id = 20L;
        shop.ownerId = 1L;
        shop.shopName = "淘淘店";
        shop.status = "ACTIVE";
        when(shopService.requireActiveByOwner(1L)).thenReturn(shop);
        when(shopService.getOwnerId(20L)).thenReturn(1L);
        when(categoryService.requireEnabled(10L)).thenReturn(new Category());
        when(attributeService.template(10L)).thenReturn(List.of(material, size, color));
        when(spuAttributeValueRepository.findBySpuId(anyLong())).thenReturn(List.of());
        when(skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(anyLong())).thenReturn(List.of());
        when(skuRepository.findBySpuIdOrderByIdAsc(anyLong())).thenReturn(List.of());
    }

    private static ProductService.ProductRequest validReq() {
        return new ProductService.ProductRequest("10", "连衣裙", List.of("http://a/1.jpg"),
                List.of(new ProductService.AttributeValueRequest("100", "棉")),
                List.of(new ProductService.SkuRequest(null, 1999L, 10,
                        List.of(new ProductService.SpecRequest("101", "S")))));
    }

    private static Spu spu(long id, String status) {
        Spu s = new Spu();
        s.id = id;
        s.shopId = 20L;
        s.categoryId = 10L;
        s.title = "连衣裙";
        s.images = "[\"http://a/1.jpg\"]";
        s.status = status;
        s.soldCount = 0;
        s.createdAt = NOW;
        s.updatedAt = NOW;
        return s;
    }

    private static Sku sku(long id, long price, int stock, int locked, int sold) {
        Sku s = new Sku();
        s.id = id;
        s.spuId = 50L;
        s.price = price;
        s.stock = stock;
        s.locked = locked;
        s.sold = sold;
        return s;
    }

    @Test
    void createValidDraftPersistsSpuAttributesAndSkus() {
        when(spuRepository.saveAndFlush(any(Spu.class))).thenAnswer(inv -> inv.getArgument(0));
        when(skuRepository.saveAndFlush(any(Sku.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> resp = service.create(1L, validReq());
        assertEquals("DRAFT", resp.get("status"));
        assertEquals("连衣裙", resp.get("title"));
        verify(spuRepository).saveAndFlush(any(Spu.class));
        verify(spuAttributeValueRepository).save(any(SpuAttributeValue.class));
        verify(skuRepository).saveAndFlush(any(Sku.class));
        verify(skuSpecRepository).save(any(SkuSpec.class));
        verify(spuAttributeValueRepository).flush();
        verify(skuSpecRepository).flush();
        verify(skuRepository).flush();
    }

    @Test
    void createRejectsInvalidBasicFields() {
        assertThrows(BadRequestException.class, () -> service.create(1L, null));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("abc", "t", List.of(), List.of(), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "x".repeat(121), List.of(), List.of(), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10"),
                        List.of(), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of("ftp://a/1.jpg"), List.of(), List.of())));
        verify(spuRepository, never()).saveAndFlush(any());
    }

    @Test
    void createRejectsInvalidAttributesAndSkus() {
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(),
                        List.of(new ProductService.AttributeValueRequest("999", "x")), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(),
                        List.of(new ProductService.AttributeValueRequest("101", "S")), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(),
                        List.of(new ProductService.AttributeValueRequest("100", "棉"),
                                new ProductService.AttributeValueRequest("100", "麻")), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(),
                        List.of(new ProductService.AttributeValueRequest("100", " ")), List.of())));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(),
                        List.of(new ProductService.AttributeValueRequest("102", "绿")), List.of())));

        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, null, 1, List.of())))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, -1L, 1, List.of())))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, ProductService.MAX_SKU_PRICE + 1, 1, List.of())))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, null, List.of())))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, -1, List.of())))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, 1,
                                List.of(new ProductService.SpecRequest("999", "S")))))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, 1,
                                List.of(new ProductService.SpecRequest("100", "棉")))))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, 1,
                                List.of(new ProductService.SpecRequest("101", "XL")))))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, 1, List.of(
                                new ProductService.SpecRequest("101", "S"),
                                new ProductService.SpecRequest("101", "M")))))));
        assertThrows(BadRequestException.class, () -> service.create(1L,
                new ProductService.ProductRequest("10", "t", List.of(), List.of(),
                        List.of(new ProductService.SkuRequest(null, 1L, 1,
                                        List.of(new ProductService.SpecRequest("101", "S"))),
                                new ProductService.SkuRequest(null, 2L, 1,
                                        List.of(new ProductService.SpecRequest("101", "S")))))));
        verify(spuRepository, never()).saveAndFlush(any());
    }

    @Test
    void onSaleSuccessForDraftAndOffSale() {
        for (String status : List.of("DRAFT", "OFF_SALE")) {
            Spu spu = spu(50L, status);
            when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
            when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, 1999L, 10, 0, 0)));
            SpuAttributeValue v = new SpuAttributeValue();
            v.attributeId = 100L;
            v.valueText = "棉";
            when(spuAttributeValueRepository.findBySpuId(50L)).thenReturn(List.of(v));
            when(skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(11L)).thenReturn(List.of(spec(101L, "S")));
            when(spuRepository.onSale(eqLong(50L), any())).thenReturn(1);

            Map<String, Object> resp = service.onSale(1L, 50L);
            assertEquals("ON_SALE", resp.get("status"));
            assertEquals(NOW, resp.get("onSaleAt"));
        }
    }

    @Test
    void onSaleRejectsWrongStateOwnerAndMissingData() {
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        assertThrows(InvalidStateException.class, () -> service.onSale(1L, 50L));

        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "DRAFT")));
        when(shopService.getOwnerId(20L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.onSale(1L, 50L));
        when(shopService.getOwnerId(20L)).thenReturn(1L);

        Spu spu = spu(50L, "DRAFT");
        spu.title = "x".repeat(61);
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        spu.title = "连衣裙";
        spu.images = "[]";
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        spu.images = "[\"http://a/1.jpg\"]";
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of());
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, 0L, 10, 0, 0)));
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, ProductService.MAX_SKU_PRICE + 1, 10, 0, 0)));
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, 1999L, 10, 0, 0)));
        when(spuAttributeValueRepository.findBySpuId(50L)).thenReturn(List.of());
        BadRequestException ex = assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));
        assertTrue(ex.getMessage().contains("材质"));
    }

    @Test
    void onSaleRejectsInvalidTemplateValueAndCasRace() {
        Spu spu = spu(50L, "DRAFT");
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, 1999L, 10, 0, 0)));
        SpuAttributeValue materialVal = new SpuAttributeValue();
        materialVal.attributeId = 100L;
        materialVal.valueText = "棉";
        SpuAttributeValue colorVal = new SpuAttributeValue();
        colorVal.attributeId = 102L;
        colorVal.valueText = "绿";
        when(spuAttributeValueRepository.findBySpuId(50L)).thenReturn(List.of(materialVal, colorVal));
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        colorVal.valueText = "红";
        when(skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(11L)).thenReturn(List.of(spec(101L, "XL")));
        assertThrows(BadRequestException.class, () -> service.onSale(1L, 50L));

        when(skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(11L)).thenReturn(List.of(spec(101L, "S")));
        when(spuRepository.onSale(eqLong(50L), any())).thenReturn(0);
        assertThrows(InvalidStateException.class, () -> service.onSale(1L, 50L));
    }

    @Test
    void offSaleSuccessAndGuards() {
        Spu spu = spu(50L, "ON_SALE");
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
        when(spuRepository.offSale(eqLong(50L), any())).thenReturn(1);
        assertEquals("OFF_SALE", service.offSale(1L, 50L).get("status"));

        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "DRAFT")));
        assertThrows(InvalidStateException.class, () -> service.offSale(1L, 50L));

        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        when(shopService.getOwnerId(20L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.offSale(1L, 50L));
        when(shopService.getOwnerId(20L)).thenReturn(1L);
        when(spuRepository.offSale(eqLong(50L), any())).thenReturn(0);
        assertThrows(InvalidStateException.class, () -> service.offSale(1L, 50L));

        when(spuRepository.findById(51L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.offSale(1L, 51L));
    }

    @Test
    void updateSwapSkusClearsOldSignaturesAndSucceeds() {
        Spu spu = spu(50L, "DRAFT");
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
        when(spuRepository.saveAndFlush(any(Spu.class))).thenAnswer(inv -> inv.getArgument(0));
        Sku s = sku(11L, 1500L, 10, 0, 0);
        Sku m = sku(12L, 1600L, 10, 0, 0);
        s.specSignature = "101:S";
        m.specSignature = "101:M";
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(s, m));
        when(skuRepository.save(any(Sku.class))).thenAnswer(inv -> inv.getArgument(0));
        when(skuRepository.saveAndFlush(any(Sku.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductService.ProductRequest req = new ProductService.ProductRequest("10", "交换规格",
                List.of("http://a/2.jpg"),
                List.of(new ProductService.AttributeValueRequest("100", "棉")),
                List.of(new ProductService.SkuRequest("11", 1500L, 10,
                                List.of(new ProductService.SpecRequest("101", "M"))),
                        new ProductService.SkuRequest("12", 1600L, 10,
                                List.of(new ProductService.SpecRequest("101", "S")))));
        service.update(1L, 50L, req);
        assertEquals("101:M", s.specSignature);
        assertEquals("101:S", m.specSignature);
        verify(skuRepository, never()).delete(any());
    }

    @Test
    void updateDraftReplacesAttributesAndSkus() {
        Spu spu = spu(50L, "DRAFT");
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu));
        when(spuRepository.saveAndFlush(any(Spu.class))).thenAnswer(inv -> inv.getArgument(0));
        Sku existing = sku(11L, 1500L, 10, 1, 1);
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(existing));
        when(skuRepository.save(any(Sku.class))).thenAnswer(inv -> inv.getArgument(0));
        when(skuRepository.saveAndFlush(any(Sku.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductService.ProductRequest req = new ProductService.ProductRequest("10", "新标题",
                List.of("http://a/2.jpg"),
                List.of(new ProductService.AttributeValueRequest("100", "棉")),
                List.of(new ProductService.SkuRequest("11", 2000L, 5,
                        List.of(new ProductService.SpecRequest("101", "M")))));
        Map<String, Object> resp = service.update(1L, 50L, req);
        assertEquals("新标题", resp.get("title"));
        verify(spuAttributeValueRepository).deleteBySpuId(50L);
        verify(skuSpecRepository).deleteBySkuId(11L);
        verify(skuRepository).save(existing);
        verify(skuRepository, never()).delete(any());
    }

    @Test
    void updateRejectsOnSaleWrongOwnerAndOccupiedSkuChanges() {
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        assertThrows(InvalidStateException.class, () -> service.update(1L, 50L, validReq()));

        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "DRAFT")));
        when(shopService.getOwnerId(20L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.update(1L, 50L, validReq()));
        when(shopService.getOwnerId(20L)).thenReturn(1L);

        when(spuRepository.saveAndFlush(any(Spu.class))).thenAnswer(inv -> inv.getArgument(0));
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(sku(11L, 1500L, 10, 1, 1)));
        ProductService.ProductRequest tooLowStock = new ProductService.ProductRequest("10", "t",
                List.of("http://a/1.jpg"), List.of(),
                List.of(new ProductService.SkuRequest("11", 2000L, 1, List.of())));
        assertThrows(BadRequestException.class, () -> service.update(1L, 50L, tooLowStock));

        ProductService.ProductRequest foreignSku = new ProductService.ProductRequest("10", "t",
                List.of("http://a/1.jpg"), List.of(),
                List.of(new ProductService.SkuRequest("99", 2000L, 5, List.of())));
        assertThrows(BadRequestException.class, () -> service.update(1L, 50L, foreignSku));

        ProductService.ProductRequest deleteOccupied = new ProductService.ProductRequest("10", "t",
                List.of("http://a/1.jpg"), List.of(), List.of());
        assertThrows(BadRequestException.class, () -> service.update(1L, 50L, deleteOccupied));

        when(spuRepository.findById(51L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.update(1L, 51L, validReq()));
    }

    @Test
    void gettersAndParsing() {
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        when(skuRepository.findById(11L)).thenReturn(Optional.of(sku(11L, 1999L, 10, 3, 2)));
        when(skuRepository.findBySpuId(50L)).thenReturn(List.of(
                sku(11L, 1999L, 10, 0, 0), sku(12L, 2999L, 5, 0, 0)));
        when(skuRepository.findBySpuIdOrderByIdAsc(50L)).thenReturn(List.of(
                sku(11L, 1999L, 10, 0, 0), sku(12L, 2999L, 5, 0, 0)));

        assertEquals("连衣裙", service.getSpu(50L).title());
        assertEquals(5, service.getSku(11L).availableStock());
        assertEquals(2, service.getSkusBySpu(50L).size());
        assertEquals(1999L, service.minPrice(50L));
        assertEquals(2999L, service.maxPrice(50L));
        assertNull(service.getSpu(99L));
        assertNull(service.getSku(99L));
        assertEquals(List.of(), service.parseImages(null));
        assertEquals(List.of(), service.parseImages("not-json"));
        assertEquals(List.of("http://a/1.jpg"), service.parseImages("[\"http://a/1.jpg\"]"));
    }

    @Test
    void specTextSortsByNameAndMerchantAccessChecksOwnership() {
        when(skuRepository.findById(11L)).thenReturn(Optional.of(sku(11L, 1999L, 10, 0, 0)));
        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        when(skuSpecRepository.findBySkuIdOrderBySortAscIdAsc(11L)).thenReturn(List.of(
                spec(102L, "红"), spec(101L, "S")));
        assertEquals("尺码:S;颜色:红", service.specText(11L));

        when(spuRepository.findById(50L)).thenReturn(Optional.of(spu(50L, "ON_SALE")));
        assertEquals("50", service.merchantDetail(1L, 50L).get("spuId"));
        when(shopService.getOwnerId(20L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.merchantDetail(1L, 50L));
        when(shopService.getOwnerId(20L)).thenReturn(1L);
        when(spuRepository.findById(51L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.merchantDetail(1L, 51L));
    }

    @Test
    void merchantListValidatesStatusAndReturnsPage() {
        Page<Spu> page = new PageImpl<>(List.of(spu(50L, "DRAFT")), PageRequest.of(0, 20), 1);
        when(spuRepository.findByShopId(eqLong(20L), any())).thenReturn(page);
        assertEquals(1, service.merchantList(1L, null, 1, 20).list().size());
        assertThrows(BadRequestException.class, () -> service.merchantList(1L, "UNKNOWN", 1, 20));
    }

    private static long eqLong(long v) {
        return org.mockito.ArgumentMatchers.eq(v);
    }

    private static SkuSpec spec(long attributeId, String value) {
        SkuSpec s = new SkuSpec();
        s.attributeId = attributeId;
        s.specValue = value;
        return s;
    }
}
