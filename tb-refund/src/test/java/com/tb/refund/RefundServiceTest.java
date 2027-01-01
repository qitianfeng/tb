package com.tb.refund;

import com.tb.catalog.inventory.InventoryService;
import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.PaymentLookupPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.SystemException;
import com.tb.payment.gateway.PaymentGateway;
import com.tb.refund.domain.Refund;
import com.tb.refund.repository.RefundRepository;
import com.tb.refund.service.RefundService;
import com.tb.refund.service.RefundStateMachine;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefundServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
    private static final Duration DEADLINE = Duration.ofHours(48);

    private RefundRepository refundRepository;
    private RefundStateMachine refundStateMachine;
    private OrderService orderService;
    private OrderStateMachine orderStateMachine;
    private ShopService shopService;
    private InventoryService inventoryService;
    private PaymentGateway paymentGateway;
    private PaymentLookupPort paymentLookupPort;
    private AuditPort auditPort;
    private NotificationPort notificationPort;
    private UserService userService;
    private RefundService service;
    private Shop shop;

    @BeforeEach
    void setUp() {
        refundRepository = mock(RefundRepository.class);
        refundStateMachine = mock(RefundStateMachine.class);
        orderService = mock(OrderService.class);
        orderStateMachine = mock(OrderStateMachine.class);
        shopService = mock(ShopService.class);
        inventoryService = mock(InventoryService.class);
        paymentGateway = mock(PaymentGateway.class);
        paymentLookupPort = mock(PaymentLookupPort.class);
        when(paymentLookupPort.findPaymentNoByOrderNo("O50")).thenReturn(Optional.of("P1"));
        auditPort = mock(AuditPort.class);
        notificationPort = mock(NotificationPort.class);
        userService = mock(UserService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AuditPort> ap = mock(ObjectProvider.class);
        when(ap.getIfAvailable()).thenReturn(auditPort);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        service = new RefundService(refundRepository, refundStateMachine, orderService, orderStateMachine,
                shopService, inventoryService, paymentGateway, paymentLookupPort,
                new SnowflakeIdGenerator(1), () -> NOW,
                ap, np, userService, DEADLINE, "13900000000");

        shop = new Shop();
        shop.id = 20L;
        shop.ownerId = 2L;
        shop.status = "ACTIVE";
        when(shopService.getById(20L)).thenReturn(shop);
        when(shopService.getOwnerId(20L)).thenReturn(2L);
        when(shopService.requireActiveByOwner(2L)).thenReturn(shop);
        when(userService.adminUserId("13900000000")).thenReturn(99L);
    }

    private static Order order(String status) {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O50";
        o.userId = 1L;
        o.shopId = 20L;
        o.status = status;
        o.payAmount = 6797L;
        return o;
    }

    private static Refund refund(String status) {
        Refund r = new Refund();
        r.id = 70L;
        r.refundNo = "R70";
        r.orderId = 50L;
        r.orderNo = "O50";
        r.shopId = 20L;
        r.userId = 1L;
        r.amount = 6797L;
        r.type = "ONLY_REFUND";
        r.status = status;
        r.restockRequired = true;
        r.activeKey = "50";
        r.previousStatus = "PAID";
        r.reason = "不想要了";
        r.deadline = NOW.plus(DEADLINE);
        r.createdAt = NOW;
        r.updatedAt = NOW;
        return r;
    }

    private static OrderItem item(long skuId, int qty) {
        OrderItem i = new OrderItem();
        i.orderNo = "O50";
        i.skuId = skuId;
        i.quantity = qty;
        return i;
    }

    @Test
    void applyCreatesPendingRefundAndMovesOrderToRefunding() {
        for (String status : List.of("PAID", "SHIPPED", "COMPLETED")) {
            when(orderService.requireByNoForUser(1L, "O50")).thenReturn(order(status));
            when(refundRepository.existsByOrderIdAndStatusIn(50L, List.of("PENDING_MERCHANT", "ARBITRATING")))
                    .thenReturn(false);
            when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
            when(refundRepository.saveAndFlush(any(Refund.class))).thenAnswer(inv -> inv.getArgument(0));

            Map<String, Object> resp = service.apply(1L, "O50", " 不想要了 ");
            assertEquals("PENDING_MERCHANT", resp.get("status"));
            assertEquals("REFUNDING", resp.get("orderStatus"));
            assertEquals(6797L, resp.get("amount"));
            assertEquals(NOW.plus(DEADLINE), resp.get("deadline"));
        }
        ArgumentCaptor<Refund> captor = ArgumentCaptor.forClass(Refund.class);
        verify(refundRepository, times(3)).saveAndFlush(captor.capture());
        Refund r = captor.getAllValues().get(0);
        assertEquals("ONLY_REFUND", r.type);
        assertEquals(true, r.restockRequired);
        assertEquals("50", r.activeKey);
        assertEquals("PAID", r.previousStatus);
        assertEquals("不想要了", r.reason);
        assertEquals(50L, r.orderId);
        assertEquals(20L, r.shopId);
        assertEquals(1L, r.userId);
        verify(notificationPort, times(3)).notify(any(NotifyCommand.class));
    }

    @Test
    void applyValidatesReasonOrderStateAndActiveRefund() {
        assertThrows(BadRequestException.class, () -> service.apply(1L, "O50", null));
        assertThrows(BadRequestException.class, () -> service.apply(1L, "O50", " "));
        assertThrows(BadRequestException.class, () -> service.apply(1L, "O50", "x".repeat(201)));

        when(orderService.requireByNoForUser(1L, "O50")).thenThrow(new ForbiddenException("无权访问该订单"));
        assertThrows(ForbiddenException.class, () -> service.apply(1L, "O50", "理由"));

        org.mockito.Mockito.doReturn(order("PENDING_PAYMENT")).when(orderService).requireByNoForUser(1L, "O50");
        assertThrows(InvalidStateException.class, () -> service.apply(1L, "O50", "理由"));

        org.mockito.Mockito.doReturn(order("PAID")).when(orderService).requireByNoForUser(1L, "O50");
        when(refundRepository.existsByOrderIdAndStatusIn(50L, List.of("PENDING_MERCHANT", "ARBITRATING")))
                .thenReturn(true);
        assertThrows(InvalidStateException.class, () -> service.apply(1L, "O50", "理由"));

        when(refundRepository.existsByOrderIdAndStatusIn(50L, List.of("PENDING_MERCHANT", "ARBITRATING")))
                .thenReturn(false);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.apply(1L, "O50", "理由"));
        verify(refundRepository, never()).saveAndFlush(any());
    }

    @Test
    void applyMapsUniqueActiveKeyRace() {
        when(orderService.requireByNoForUser(1L, "O50")).thenReturn(order("PAID"));
        when(refundRepository.existsByOrderIdAndStatusIn(50L, List.of("PENDING_MERCHANT", "ARBITRATING")))
                .thenReturn(false);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(refundRepository.saveAndFlush(any(Refund.class))).thenThrow(new DataIntegrityViolationException("dup"));
        assertThrows(InvalidStateException.class, () -> service.apply(1L, "O50", "理由"));
    }

    @Test
    void listByOrderReturnsRefundViews() {
        when(orderService.requireByNoForUser(1L, "O50")).thenReturn(order("PAID"));
        when(refundRepository.findByOrderNoOrderByCreatedAtDescIdDesc("O50")).thenReturn(List.of(refund("REFUNDED")));
        Map<String, Object> resp = service.listByOrder(1L, "O50");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) resp.get("list");
        assertEquals(1, list.size());
        assertEquals("R70", list.get(0).get("refundNo"));
        assertEquals("REFUNDED", list.get(0).get("status"));
        assertEquals(true, list.get(0).get("restockRequired"));
    }

    @Test
    void detailAllowsBuyerAdminAndShopOwnerOnly() {
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(orderService.requireByNo("O50")).thenReturn(order("REFUNDING"));

        assertEquals("R70", service.detail(1L, List.of("BUYER"), "R70").get("refundNo"));
        assertEquals("R70", service.detail(9L, List.of("PLATFORM_ADMIN"), "R70").get("refundNo"));
        assertEquals("R70", service.detail(2L, List.of("MERCHANT"), "R70").get("refundNo"));
        assertThrows(ForbiddenException.class, () -> service.detail(3L, List.of("BUYER"), "R70"));

        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> service.detail(2L, List.of("MERCHANT"), "R70"));
        when(refundRepository.findByRefundNo("R99")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.detail(1L, List.of("BUYER"), "R99"));
    }

    @Test
    void merchantAgreeRefundsRestocksInSkuOrderAndNotifies() {
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(refundStateMachine.agree(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(orderService.items("O50")).thenReturn(new ArrayList<>(List.of(item(12L, 1), item(11L, 2))));

        Map<String, Object> resp = service.merchantAgree(2L, "R70");
        assertEquals("REFUNDED", resp.get("status"));
        assertEquals("REFUNDED", resp.get("orderStatus"));
        verify(paymentGateway).refund("P1", "R70", 6797L);
        InOrder order = inOrder(inventoryService);
        order.verify(inventoryService).restock("R70", 11L, 2, true);
        order.verify(inventoryService).restock("R70", 12L, 1, true);
        verify(auditPort).record(any(AuditCommand.class));
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void merchantAgreeSkipsRestockWhenNotRequired() {
        Refund r = refund("PENDING_MERCHANT");
        r.restockRequired = false;
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(r));
        when(refundStateMachine.agree(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        service.merchantAgree(2L, "R70");
        verify(paymentGateway).refund("P1", "R70", 6797L);
        verify(inventoryService, never()).restock(anyString(), anyLong(), anyInt(), anyBoolean());
    }

    @Test
    void merchantAgreeRejectsWrongStateOwnerAndCasRace() {
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> service.merchantAgree(2L, "R70"));
        when(shopService.getById(20L)).thenReturn(shop);

        when(refundRepository.findByRefundNo("R71")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.merchantAgree(2L, "R71"));

        Refund arbitrating = refund("ARBITRATING");
        when(refundRepository.findByRefundNo("R72")).thenReturn(Optional.of(arbitrating));
        assertThrows(InvalidStateException.class, () -> service.merchantAgree(2L, "R72"));

        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(refundStateMachine.agree(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.merchantAgree(2L, "R70"));

        when(refundStateMachine.agree(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.merchantAgree(2L, "R70"));
    }

    @Test
    void merchantRejectRestoresPreviousStatusAndValidatesReason() {
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(refundStateMachine.reject(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), eq("不符合"), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);

        Map<String, Object> resp = service.merchantReject(2L, "R70", " 不符合 ");
        assertEquals("REJECTED", resp.get("status"));
        assertEquals("PAID", resp.get("orderStatus"));
        verify(orderStateMachine).transit(eq("O50"), any(), eq(com.tb.trade.domain.OrderStatus.PAID),
                any(), any(), anyLong(), eq("不符合"));
        verify(auditPort).record(any(AuditCommand.class));
        verify(notificationPort).notify(any(NotifyCommand.class));

        assertThrows(BadRequestException.class, () -> service.merchantReject(2L, "R70", " "));
        assertThrows(BadRequestException.class, () -> service.merchantReject(2L, "R70", "x".repeat(201)));

        when(refundStateMachine.reject(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), eq("不符合"), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.merchantReject(2L, "R70", "不符合"));

        when(refundStateMachine.reject(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), eq("不符合"), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.merchantReject(2L, "R70", "不符合"));
    }

    @Test
    void rejectFallsBackToPaidWhenPreviousStatusUnknown() {
        Refund r = refund("PENDING_MERCHANT");
        r.previousStatus = "BROKEN";
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(r));
        when(refundStateMachine.reject(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), eq("no"), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        assertEquals("PAID", service.merchantReject(2L, "R70", "no").get("orderStatus"));
    }

    @Test
    void adminArbitrateApprovesOrRejectsArbitratingRefund() {
        assertThrows(BadRequestException.class, () -> service.adminArbitrate(99L, "R70", null, null));
        assertThrows(BadRequestException.class, () -> service.adminArbitrate(99L, "R70", false, " "));
        assertThrows(BadRequestException.class, () -> service.adminArbitrate(99L, "R70", false, "x".repeat(201)));

        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.adminArbitrate(99L, "R70", true, null));

        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        assertThrows(InvalidStateException.class, () -> service.adminArbitrate(99L, "R70", true, null));

        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("ARBITRATING")));
        when(refundStateMachine.agree(eq("R70"), eq("ARBITRATING"), eq(99L), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        assertEquals("REFUNDED", service.adminArbitrate(99L, "R70", true, null).get("status"));
        verify(paymentGateway).refund("P1", "R70", 6797L);

        Refund r71 = refund("ARBITRATING");
        r71.refundNo = "R71";
        when(refundRepository.findByRefundNo("R71")).thenReturn(Optional.of(r71));
        when(refundStateMachine.reject(eq("R71"), eq("ARBITRATING"), eq(99L), eq("证据不足"), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        Map<String, Object> rejected = service.adminArbitrate(99L, "R71", false, "证据不足");
        assertEquals("REJECTED", rejected.get("status"));
    }

    @Test
    void transferOneOnlyTransfersExpiredPendingRefunds() {
        assertFalse(service.transferOne("R70"));
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("REFUNDED")));
        assertFalse(service.transferOne("R70"));

        Refund future = refund("PENDING_MERCHANT");
        future.deadline = NOW.plusSeconds(1);
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(future));
        assertFalse(service.transferOne("R70"));

        Refund expired = refund("PENDING_MERCHANT");
        expired.deadline = NOW;
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(expired));
        when(refundStateMachine.transferArbitrating("R70", NOW)).thenReturn(false);
        assertFalse(service.transferOne("R70"));

        when(refundStateMachine.transferArbitrating("R70", NOW)).thenReturn(true);
        assertTrue(service.transferOne("R70"));
        ArgumentCaptor<NotifyCommand> captor = ArgumentCaptor.forClass(NotifyCommand.class);
        verify(notificationPort, times(2)).notify(captor.capture());
        assertEquals(1L, captor.getAllValues().get(0).recipientUserId());
        assertEquals(99L, captor.getAllValues().get(1).recipientUserId());
        assertEquals("ARBITRATION_TRANSFERRED", captor.getAllValues().get(0).eventType());
    }

    @Test
    void transferOneSkipsAdminNotificationWhenAdminMissing() {
        Refund expired = refund("PENDING_MERCHANT");
        expired.deadline = NOW.minusSeconds(1);
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(expired));
        when(refundStateMachine.transferArbitrating("R70", NOW)).thenReturn(true);
        when(userService.adminUserId("13900000000")).thenReturn(0L);
        assertTrue(service.transferOne("R70"));
        verify(notificationPort, times(1)).notify(any(NotifyCommand.class));
    }

    @Test
    void merchantRejectStoresSpecialReasonAsValidJsonAndRefundUsesPaymentNo() throws Exception {
        Refund r = refund("PENDING_MERCHANT");
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(r));
        String reason = "a\\b\nc\"d\t";
        when(refundStateMachine.reject(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), eq(reason.trim()), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), eq(reason.trim()))).thenReturn(true);
        service.merchantReject(2L, "R70", reason);
        ArgumentCaptor<AuditCommand> captor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditPort).record(captor.capture());
        com.fasterxml.jackson.databind.JsonNode detail =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(captor.getValue().detailJson());
        assertEquals(reason.trim(), detail.path("reason").asText());

        when(paymentLookupPort.findPaymentNoByOrderNo("O50")).thenReturn(Optional.empty());
        when(refundRepository.findByRefundNo("R70")).thenReturn(Optional.of(refund("PENDING_MERCHANT")));
        when(refundStateMachine.agree(eq("R70"), eq("PENDING_MERCHANT"), eq(2L), any())).thenReturn(true);
        when(orderStateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        assertThrows(SystemException.class, () -> service.merchantAgree(2L, "R70"));
        verify(paymentGateway, never()).refund(any(), any(), anyLong());
    }

    @Test
    void listEndpointsValidatePagingAndStatus() {
        when(refundRepository.findByShopId(eq(20L), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(refund("PENDING_MERCHANT")), PageRequest.of(0, 20), 1));
        when(refundRepository.findAll(any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(refund("ARBITRATING")), PageRequest.of(0, 20), 1));

        assertEquals(1, service.merchantList(2L, null, 1, 20).list().size());
        assertEquals(1, service.adminList(null, 1, 20).list().size());
        assertThrows(BadRequestException.class, () -> service.merchantList(2L, "UNKNOWN", 1, 20));
        assertThrows(BadRequestException.class, () -> service.adminList("UNKNOWN", 1, 20));
        assertThrows(BadRequestException.class, () -> service.adminList(null, 0, 20));
        assertThrows(BadRequestException.class, () -> service.merchantList(2L, null, 1, 101));
    }
}
