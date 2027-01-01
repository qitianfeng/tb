package com.tb.trade;

import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.service.ProductService;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.StockShortageException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.CartItem;
import com.tb.trade.repository.CartItemRepository;
import com.tb.trade.service.CartService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CartServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private CartItemRepository cartItemRepository;
    private ProductService productService;
    private ShopService shopService;
    private CartService service;

    @BeforeEach
    void setUp() {
        cartItemRepository = mock(CartItemRepository.class);
        productService = mock(ProductService.class);
        shopService = mock(ShopService.class);
        service = new CartService(cartItemRepository, productService, shopService,
                new SnowflakeIdGenerator(1), () -> NOW);
        when(productService.getSku(11L)).thenReturn(new SkuInfo(11L, 10L, 1999L, 10, 2, 1));
        when(productService.getSku(12L)).thenReturn(new SkuInfo(12L, 11L, 500L, 0, 0, 0));
        when(productService.getSpu(10L)).thenReturn(new SpuInfo(10L, 20L, 30L, "连衣裙",
                "[\"http://a/1.jpg\"]", "ON_SALE", 0, null));
        when(productService.getSpu(11L)).thenReturn(new SpuInfo(11L, 20L, 30L, "下架商品",
                "[]", "OFF_SALE", 0, null));
        when(productService.getSpu(12L)).thenReturn(new SpuInfo(12L, 20L, 30L, "正常商品",
                "[]", "ON_SALE", 0, null));
        when(productService.getSku(13L)).thenReturn(new SkuInfo(13L, 12L, 1000L, 5, 0, 0));
        when(productService.getSku(14L)).thenReturn(new SkuInfo(14L, 12L, 1000L, 1, 0, 0));
        when(productService.getSku(15L)).thenReturn(new SkuInfo(15L, 12L, 1000L, 5, 5, 0));
        when(productService.getSku(16L)).thenReturn(null);
        when(productService.parseImages("[\"http://a/1.jpg\"]")).thenReturn(List.of("http://a/1.jpg"));
        when(productService.parseImages("[]")).thenReturn(List.of());
        when(productService.specText(anyLong())).thenReturn("尺码:S");
        Shop active = new Shop();
        active.id = 20L;
        active.ownerId = 1L;
        active.status = "ACTIVE";
        when(shopService.getById(20L)).thenReturn(active);
    }

    private static CartItem item(long id, long userId, long skuId, int qty, boolean selected) {
        CartItem c = new CartItem();
        c.id = id;
        c.userId = userId;
        c.skuId = skuId;
        c.quantity = qty;
        c.selected = selected;
        c.createdAt = NOW;
        c.updatedAt = NOW;
        return c;
    }

    @Test
    void addNewItemAndAccumulateExisting() {
        when(cartItemRepository.findByUserIdAndSkuId(1L, 11L)).thenReturn(Optional.empty());
        when(cartItemRepository.saveAndFlush(any(CartItem.class))).thenAnswer(inv -> inv.getArgument(0));
        Map<String, Object> resp = service.add(1L, new CartService.CartAddRequest("11", 2));
        assertEquals(2, resp.get("quantity"));
        verify(cartItemRepository).saveAndFlush(any(CartItem.class));

        CartItem existing = item(5L, 1L, 11L, 2, true);
        when(cartItemRepository.findByUserIdAndSkuId(1L, 11L)).thenReturn(Optional.of(existing));
        Map<String, Object> resp2 = service.add(1L, new CartService.CartAddRequest("11", 3));
        assertEquals(5, resp2.get("quantity"));
        assertEquals("5", resp2.get("cartItemId"));
        assertEquals(5, existing.quantity);
    }

    @Test
    void addValidatesQuantitySkuProductShopAndStock() {
        assertThrows(BadRequestException.class, () -> service.add(1L, null));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("11", null)));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 0)));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 100)));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("abc", 1)));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("0", 1)));

        when(productService.getSku(99L)).thenReturn(null);
        assertThrows(NotFoundException.class, () -> service.add(1L, new CartService.CartAddRequest("99", 1)));

        when(productService.getSku(12L)).thenReturn(new SkuInfo(12L, 11L, 500L, 5, 0, 0));
        assertThrows(NotFoundException.class, () -> service.add(1L, new CartService.CartAddRequest("12", 1)));

        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 1)));
        Shop inactive = new Shop();
        inactive.id = 20L;
        inactive.status = "REJECTED";
        when(shopService.getById(20L)).thenReturn(inactive);
        assertThrows(ForbiddenException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 1)));
        when(shopService.getById(20L)).thenReturn(activeShop());

        when(cartItemRepository.findByUserIdAndSkuId(1L, 11L)).thenReturn(Optional.of(item(5L, 1L, 11L, 6, true)));
        assertThrows(BadRequestException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 94)));
        when(cartItemRepository.findByUserIdAndSkuId(1L, 11L)).thenReturn(Optional.of(item(5L, 1L, 11L, 5, true)));
        assertThrows(StockShortageException.class, () -> service.add(1L, new CartService.CartAddRequest("11", 3)));
        verify(cartItemRepository, never()).saveAndFlush(any());
    }

    private static Shop activeShop() {
        Shop s = new Shop();
        s.id = 20L;
        s.ownerId = 1L;
        s.status = "ACTIVE";
        return s;
    }

    @Test
    void listMarksOverflowingSubtotalAsInvalid() {
        when(productService.getSku(17L)).thenReturn(new SkuInfo(17L, 10L, Long.MAX_VALUE, 10, 0, 0));
        when(cartItemRepository.findByUserIdOrderByUpdatedAtDescIdDesc(1L))
                .thenReturn(List.of(item(101L, 1L, 17L, 2, true)));
        Map<String, Object> resp = service.list(1L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) resp.get("items");
        assertEquals(false, items.get(0).get("valid"));
        assertEquals("AMOUNT_OVERFLOW", items.get(0).get("invalidReason"));
        assertEquals(0L, items.get(0).get("subtotal"));
        assertEquals(0L, resp.get("selectedAmount"));
    }

    @Test
    void listMarksInvalidReasonsAndSumsSelectedValidItems() {
        List<CartItem> items = List.of(
                item(1L, 1L, 11L, 2, true),
                item(2L, 1L, 13L, 1, true),
                item(3L, 1L, 12L, 1, true),
                item(4L, 1L, 14L, 2, true),
                item(5L, 1L, 15L, 1, false),
                item(6L, 1L, 16L, 1, true));
        when(cartItemRepository.findByUserIdOrderByUpdatedAtDescIdDesc(1L)).thenReturn(items);

        Map<String, Object> resp = service.list(1L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) resp.get("items");
        assertEquals(6, list.size());
        assertEquals(true, list.get(0).get("valid"));
        assertEquals(3998L, list.get(0).get("subtotal"));
        assertEquals(true, list.get(1).get("valid"));
        assertEquals(false, list.get(2).get("valid"));
        assertEquals("PRODUCT_OFF_SALE", list.get(2).get("invalidReason"));
        assertEquals(false, list.get(3).get("valid"));
        assertEquals("STOCK_INSUFFICIENT", list.get(3).get("invalidReason"));
        assertEquals(false, list.get(4).get("valid"));
        assertEquals("STOCK_EMPTY", list.get(4).get("invalidReason"));
        assertEquals(false, list.get(5).get("valid"));
        assertEquals("PRODUCT_OFF_SALE", list.get(5).get("invalidReason"));
        assertEquals(4998L, resp.get("selectedAmount"));
    }

    @Test
    void listReportsShopInactive() {
        Shop inactive = new Shop();
        inactive.id = 20L;
        inactive.status = "REJECTED";
        when(shopService.getById(20L)).thenReturn(inactive);
        when(cartItemRepository.findByUserIdOrderByUpdatedAtDescIdDesc(1L)).thenReturn(List.of(item(1L, 1L, 11L, 1, true)));
        Map<String, Object> resp = service.list(1L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) resp.get("items");
        assertEquals("SHOP_INACTIVE", list.get(0).get("invalidReason"));
        assertEquals(0L, resp.get("selectedAmount"));
    }

    @Test
    void updateValidatesOwnershipQuantityAndStock() {
        assertThrows(BadRequestException.class, () -> service.update(1L, "1", null));
        assertThrows(BadRequestException.class, () -> service.update(1L, "1", new CartService.CartUpdateRequest(null, null)));
        assertThrows(BadRequestException.class, () -> service.update(1L, "abc", new CartService.CartUpdateRequest(1, null)));
        when(cartItemRepository.findById(1L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.update(1L, "1", new CartService.CartUpdateRequest(1, null)));

        CartItem item = item(1L, 2L, 11L, 1, true);
        when(cartItemRepository.findById(1L)).thenReturn(Optional.of(item));
        assertThrows(ForbiddenException.class, () -> service.update(1L, "1", new CartService.CartUpdateRequest(2, null)));

        CartItem own = item(2L, 1L, 11L, 1, true);
        when(cartItemRepository.findById(2L)).thenReturn(Optional.of(own));
        assertThrows(BadRequestException.class, () -> service.update(1L, "2", new CartService.CartUpdateRequest(0, null)));
        assertThrows(BadRequestException.class, () -> service.update(1L, "2", new CartService.CartUpdateRequest(100, null)));
        assertThrows(StockShortageException.class, () -> service.update(1L, "2", new CartService.CartUpdateRequest(8, null)));

        Map<String, Object> resp = service.update(1L, "2", new CartService.CartUpdateRequest(3, false));
        assertEquals(3, own.quantity);
        assertEquals(false, own.selected);
        assertEquals(false, resp.get("selected"));
        verify(cartItemRepository).saveAndFlush(own);
    }

    @Test
    void deleteAndSelectionOwnershipRules() {
        when(cartItemRepository.findById(1L)).thenReturn(Optional.of(item(1L, 2L, 11L, 1, true)));
        assertThrows(ForbiddenException.class, () -> service.delete(1L, "1"));
        when(cartItemRepository.findById(2L)).thenReturn(Optional.of(item(2L, 1L, 11L, 1, true)));
        service.delete(1L, "2");
        verify(cartItemRepository).delete(any(CartItem.class));
        assertThrows(BadRequestException.class, () -> service.delete(1L, "abc"));
        when(cartItemRepository.findById(3L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.delete(1L, "3"));

        assertThrows(BadRequestException.class, () -> service.selection(1L, null));
        assertThrows(BadRequestException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of("1"), null)));
        assertThrows(BadRequestException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of(), true)));
        assertThrows(BadRequestException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of("1", "1"), true)));
        assertThrows(BadRequestException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of("abc"), true)));

        CartItem a = item(4L, 1L, 11L, 1, true);
        CartItem b = item(5L, 1L, 11L, 1, true);
        when(cartItemRepository.findById(4L)).thenReturn(Optional.of(a));
        when(cartItemRepository.findById(5L)).thenReturn(Optional.of(b));
        Map<String, Object> resp = service.selection(1L,
                new CartService.CartSelectionRequest(List.of("4", "5"), false));
        assertEquals(2, resp.get("updated"));
        assertFalse(a.selected);
        assertFalse(b.selected);
        org.mockito.ArgumentCaptor<Iterable<CartItem>> saved = org.mockito.ArgumentCaptor.forClass(Iterable.class);
        verify(cartItemRepository).saveAll(saved.capture());
        List<CartItem> savedList = new java.util.ArrayList<>();
        saved.getValue().forEach(savedList::add);
        assertEquals(2, savedList.size());
        assertTrue(savedList.containsAll(List.of(a, b)));

        when(cartItemRepository.findById(6L)).thenReturn(Optional.of(item(6L, 2L, 11L, 1, true)));
        assertThrows(ForbiddenException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of("6"), true)));
        when(cartItemRepository.findById(7L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.selection(1L,
                new CartService.CartSelectionRequest(List.of("7"), true)));
        assertTrue(a.id > 0);
    }
}
