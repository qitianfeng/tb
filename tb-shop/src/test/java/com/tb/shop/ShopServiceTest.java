package com.tb.shop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.CategoryLookupPort;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.domain.ShopAuditLog;
import com.tb.shop.repository.ShopAuditLogRepository;
import com.tb.shop.repository.ShopRepository;
import com.tb.shop.service.ShopService;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private ShopRepository shopRepository;
    private ShopAuditLogRepository auditLogRepository;
    private UserService userService;
    private CategoryLookupPort categoryPort;
    private NotificationPort notificationPort;
    private AuditPort auditPort;
    private ShopService service;

    @BeforeEach
    void setUp() {
        shopRepository = mock(ShopRepository.class);
        auditLogRepository = mock(ShopAuditLogRepository.class);
        userService = mock(UserService.class);
        categoryPort = mock(CategoryLookupPort.class);
        notificationPort = mock(NotificationPort.class);
        auditPort = mock(AuditPort.class);
        TimeProvider time = () -> NOW;
        service = new ShopService(shopRepository, auditLogRepository, new SnowflakeIdGenerator(1), time,
                userService, provider(categoryPort), provider(notificationPort), provider(auditPort));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(value);
        return p;
    }

    private static ShopService.ShopApplyRequest req(String name, String categoryId, String contact, String phone) {
        return new ShopService.ShopApplyRequest(name, categoryId, contact, phone);
    }

    @Test
    void applyCreatesPendingShopAndNotifies() {
        when(shopRepository.existsByOwnerId(1L)).thenReturn(false);
        when(shopRepository.existsByShopName("淘淘小店")).thenReturn(false);
        when(categoryPort.exists(10L)).thenReturn(true);
        when(categoryPort.existsAndEnabled(10L)).thenReturn(true);
        when(shopRepository.saveAndFlush(any(Shop.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> resp = service.apply(1L, req(" 淘淘小店 ", "10", " 张三 ", "13800000001"));
        assertEquals("PENDING_REVIEW", resp.get("status"));
        String shopId = (String) resp.get("shopId");
        verify(shopRepository).saveAndFlush(any(Shop.class));
        verify(notificationPort, times(1)).notify(any(NotifyCommand.class));
    }

    @Test
    void applyValidatesAllFields() {
        assertThrows(BadRequestException.class, () -> service.apply(1L, null));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req(" ", "10", "张三", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("x".repeat(31), "10", "张三", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", null, "张三", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "0", "张三", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "abc", "张三", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", " ", "13800000001")));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", "张三", "12345")));
        verify(shopRepository, never()).saveAndFlush(any());
    }

    @Test
    void applyRejectsDuplicateOwnerOrNameAndInvalidCategory() {
        when(shopRepository.existsByOwnerId(1L)).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", "张三", "13800000001")));

        when(shopRepository.existsByOwnerId(1L)).thenReturn(false);
        when(shopRepository.existsByShopName("店")).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", "张三", "13800000001")));

        when(shopRepository.existsByShopName("店")).thenReturn(false);
        when(categoryPort.exists(10L)).thenReturn(false);
        assertThrows(NotFoundException.class, () -> service.apply(1L, req("店", "10", "张三", "13800000001")));

        when(categoryPort.exists(10L)).thenReturn(true);
        when(categoryPort.existsAndEnabled(10L)).thenReturn(false);
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", "张三", "13800000001")));
    }

    @Test
    void applyMapsUniqueConstraintViolation() {
        when(categoryPort.exists(10L)).thenReturn(true);
        when(categoryPort.existsAndEnabled(10L)).thenReturn(true);
        when(shopRepository.saveAndFlush(any(Shop.class))).thenThrow(new DataIntegrityViolationException("dup"));
        assertThrows(BadRequestException.class, () -> service.apply(1L, req("店", "10", "张三", "13800000001")));
    }

    @Test
    void updateShippingEnforcesBoundsAndActiveShop() {
        Shop active = shop(5L, 1L, "ACTIVE");
        when(shopRepository.findByOwnerId(1L)).thenReturn(Optional.of(active));
        when(shopRepository.updateShippingFee(eq(5L), anyLong(), any())).thenReturn(1);

        assertEquals(800L, service.updateShipping(1L, 800L).get("shippingFee"));
        assertEquals(0L, service.updateShipping(1L, 0L).get("shippingFee"));
        assertEquals(99999L, service.updateShipping(1L, 99999L).get("shippingFee"));

        assertThrows(BadRequestException.class, () -> service.updateShipping(1L, -1L));
        assertThrows(BadRequestException.class, () -> service.updateShipping(1L, 100000L));
        assertThrows(BadRequestException.class, () -> service.updateShipping(1L, null));

        active.status = "PENDING_REVIEW";
        assertThrows(ForbiddenException.class, () -> service.updateShipping(1L, 100L));
        when(shopRepository.findByOwnerId(2L)).thenReturn(Optional.empty());
        assertThrows(ForbiddenException.class, () -> service.updateShipping(2L, 100L));
    }

    @Test
    void updateShippingCasFailureIsInvalidState() {
        Shop active = shop(5L, 1L, "ACTIVE");
        when(shopRepository.findByOwnerId(1L)).thenReturn(Optional.of(active));
        when(shopRepository.updateShippingFee(eq(5L), anyLong(), any())).thenReturn(0);
        assertThrows(InvalidStateException.class, () -> service.updateShipping(1L, 100L));
    }

    @Test
    void auditApproveGrantsMerchantRoleAndRecordsAudit() {
        Shop shop = shop(5L, 1L, "PENDING_REVIEW");
        when(shopRepository.findById(5L)).thenReturn(Optional.of(shop));
        when(shopRepository.approve(eq(5L), eq(9L), any())).thenReturn(1);
        when(auditLogRepository.countByShopId(5L)).thenReturn(0L);

        Map<String, Object> resp = service.audit(9L, 5L, true, null);
        assertEquals("ACTIVE", resp.get("status"));
        verify(shopRepository).approve(eq(5L), eq(9L), any());
        verify(userService).grantRole(1L, "MERCHANT");
        verify(auditLogRepository).save(any(ShopAuditLog.class));
        verify(auditPort).record(any(AuditCommand.class));
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void auditRejectRequiresReasonAndDoesNotGrantRole() {
        Shop shop = shop(5L, 1L, "PENDING_REVIEW");
        when(shopRepository.findById(5L)).thenReturn(Optional.of(shop));
        when(shopRepository.reject(eq(5L), eq(9L), eq("资质不全"), any())).thenReturn(1);

        Map<String, Object> resp = service.audit(9L, 5L, false, " 资质不全 ");
        assertEquals("REJECTED", resp.get("status"));
        verify(shopRepository).reject(eq(5L), eq(9L), eq("资质不全"), any());
        verify(userService, never()).grantRole(anyLong(), anyString());

        assertThrows(BadRequestException.class, () -> service.audit(9L, 5L, false, " "));
        assertThrows(BadRequestException.class, () -> service.audit(9L, 5L, false, null));
        assertThrows(BadRequestException.class, () -> service.audit(9L, 5L, false, "x".repeat(201)));
        assertThrows(BadRequestException.class, () -> service.audit(9L, 5L, null, "x"));
    }

    @Test
    void auditRejectStoresReasonAsValidJson() throws Exception {
        Shop shop = shop(5L, 1L, "PENDING_REVIEW");
        when(shopRepository.findById(5L)).thenReturn(Optional.of(shop));
        when(shopRepository.reject(eq(5L), eq(9L), any(), any())).thenReturn(1);
        String reason = "a\\b\nc\"d\t";
        service.audit(9L, 5L, false, reason);
        ArgumentCaptor<AuditCommand> captor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditPort).record(captor.capture());
        JsonNode detail = new ObjectMapper().readTree(captor.getValue().detailJson());
        assertEquals(reason.trim(), detail.path("reason").asText());
    }

    @Test
    void auditRejectsWrongStateAndCasRace() {
        Shop shop = shop(5L, 1L, "ACTIVE");
        when(shopRepository.findById(5L)).thenReturn(Optional.of(shop));
        assertThrows(InvalidStateException.class, () -> service.audit(9L, 5L, true, null));

        shop.status = "PENDING_REVIEW";
        when(shopRepository.approve(eq(5L), eq(9L), any())).thenReturn(0);
        assertThrows(InvalidStateException.class, () -> service.audit(9L, 5L, true, null));

        when(shopRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.audit(9L, 99L, true, null));
    }

    @Test
    void resubmitOnlyForRejectedShop() {
        Shop shop = shop(5L, 1L, "REJECTED");
        when(shopRepository.findByOwnerId(1L)).thenReturn(Optional.of(shop));
        when(categoryPort.exists(10L)).thenReturn(true);
        when(categoryPort.existsAndEnabled(10L)).thenReturn(true);
        when(shopRepository.resubmit(eq(5L), eq("新店名"), eq(10L), eq("张三"), eq("13800000001"), any())).thenReturn(1);
        Shop fresh = shop(5L, 1L, "PENDING_REVIEW");
        fresh.shopName = "新店名";
        when(shopRepository.findById(5L)).thenReturn(Optional.of(fresh));

        Map<String, Object> resp = service.resubmit(1L, req("新店名", "10", "张三", "13800000001"));
        assertEquals("PENDING_REVIEW", resp.get("status"));
        verify(notificationPort).notify(any(NotifyCommand.class));

        shop.status = "ACTIVE";
        assertThrows(InvalidStateException.class,
                () -> service.resubmit(1L, req("新店名", "10", "张三", "13800000001")));
    }

    @Test
    void resubmitCasFailureAndNameConflict() {
        Shop shop = shop(5L, 1L, "REJECTED");
        when(shopRepository.findByOwnerId(1L)).thenReturn(Optional.of(shop));
        when(categoryPort.exists(10L)).thenReturn(true);
        when(categoryPort.existsAndEnabled(10L)).thenReturn(true);
        when(shopRepository.existsByShopName("新店名")).thenReturn(true);
        assertThrows(BadRequestException.class,
                () -> service.resubmit(1L, req("新店名", "10", "张三", "13800000001")));

        when(shopRepository.existsByShopName("新店名")).thenReturn(false);
        when(shopRepository.resubmit(eq(5L), eq("新店名"), eq(10L), eq("张三"), eq("13800000001"), any())).thenReturn(0);
        assertThrows(InvalidStateException.class,
                () -> service.resubmit(1L, req("新店名", "10", "张三", "13800000001")));
    }

    @Test
    void activeLookupsAndMine() {
        Shop active = shop(5L, 1L, "ACTIVE");
        when(shopRepository.findById(5L)).thenReturn(Optional.of(active));
        when(shopRepository.findByOwnerId(1L)).thenReturn(Optional.of(active));
        assertEquals(active, service.requireActiveById(5L));
        assertEquals(active, service.requireActiveByOwner(1L));
        assertEquals("店5", service.getShopName(5L));
        assertEquals(0L, service.getShippingFee(5L));
        assertEquals(1L, service.getOwnerId(5L));
        assertEquals("5", service.mine(1L).get("shopId"));

        active.status = "REJECTED";
        assertThrows(ForbiddenException.class, () -> service.requireActiveById(5L));
        when(shopRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.requireActiveById(99L));
        when(shopRepository.findByOwnerId(2L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.mine(2L));
    }

    private static Shop shop(long id, long ownerId, String status) {
        Shop s = new Shop();
        s.id = id;
        s.ownerId = ownerId;
        s.shopName = "店" + id;
        s.mainCategoryId = 10L;
        s.contactName = "张三";
        s.contactPhone = "13800000001";
        s.status = status;
        s.shippingFee = 0L;
        s.createdAt = NOW;
        s.updatedAt = NOW;
        return s;
    }
}
