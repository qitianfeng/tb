package com.tb.trade;

import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.NotificationPort;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Logistics;
import com.tb.trade.domain.Order;
import com.tb.trade.repository.LogisticsRepository;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import com.tb.trade.service.ShipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShipServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private ShopService shopService;
    private OrderService orderService;
    private OrderRepository orderRepository;
    private LogisticsRepository logisticsRepository;
    private OrderStateMachine stateMachine;
    private NotificationPort notificationPort;
    private ShipService service;
    private Shop shop;

    @BeforeEach
    void setUp() {
        shopService = mock(ShopService.class);
        orderService = mock(OrderService.class);
        orderRepository = mock(OrderRepository.class);
        logisticsRepository = mock(LogisticsRepository.class);
        stateMachine = mock(OrderStateMachine.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        service = new ShipService(shopService, orderService, orderRepository, logisticsRepository,
                stateMachine, new SnowflakeIdGenerator(1), () -> NOW, np);
        shop = new Shop();
        shop.id = 20L;
        shop.ownerId = 1L;
        shop.status = "ACTIVE";
        when(shopService.requireActiveByOwner(1L)).thenReturn(shop);
        when(shopService.getOwnerId(20L)).thenReturn(1L);
    }

    private static Order order(String status) {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O50";
        o.userId = 7L;
        o.shopId = 20L;
        o.status = status;
        return o;
    }

    @Test
    void shipGeneratesTrackingNoAndPersistsLogistics() {
        when(orderService.requireByNo("O50")).thenReturn(order("PAID"));
        when(logisticsRepository.existsByTrackingNo(anyString())).thenReturn(false);
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);

        Map<String, Object> resp = service.ship(1L, "O50", " 顺丰 ", null);
        assertEquals("SHIPPED", resp.get("status"));
        assertEquals("顺丰", resp.get("logisticsCompany"));
        String trackingNo = (String) resp.get("trackingNo");
        assertNotNull(trackingNo);
        assertTrue(trackingNo.startsWith("MOCK"));
        assertEquals(NOW, resp.get("shippedAt"));

        ArgumentCaptor<Logistics> captor = ArgumentCaptor.forClass(Logistics.class);
        verify(logisticsRepository).saveAndFlush(captor.capture());
        Logistics l = captor.getValue();
        assertEquals("O50", l.orderNo);
        assertEquals(20L, l.shopId);
        assertEquals("顺丰", l.company);
        assertEquals(trackingNo, l.trackingNo);
        assertEquals(NOW, l.shippedAt);
        verify(notificationPort).notify(any(NotifyCommand.class));
    }

    @Test
    void shipValidatesCompanyTrackingAndState() {
        when(orderService.requireByNo("O50")).thenReturn(order("PAID"));
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", " ", null));
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", "x".repeat(33), null));
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", "顺丰", " "));
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", "顺丰", "x".repeat(65)));

        when(orderService.requireByNo("O50")).thenReturn(order("PENDING_PAYMENT"));
        assertThrows(InvalidStateException.class, () -> service.ship(1L, "O50", "顺丰", null));

        when(orderService.requireByNo("O50")).thenReturn(order("PAID"));
        when(logisticsRepository.existsByTrackingNo("T1")).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", "顺丰", "T1"));
        verify(stateMachine, never()).transit(anyString(), any(), any(), any(), any(), anyLong(), any());
    }

    @Test
    void shipRejectsForeignOrderAndCasRaceAndDuplicateTracking() {
        Order foreign = order("PAID");
        foreign.shopId = 21L;
        when(orderService.requireByNo("O50")).thenReturn(foreign);
        when(shopService.getOwnerId(21L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.ship(1L, "O50", "顺丰", null));

        when(orderService.requireByNo("O50")).thenReturn(order("PAID"));
        when(logisticsRepository.existsByTrackingNo(anyString())).thenReturn(false);
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.ship(1L, "O50", "顺丰", null));

        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(logisticsRepository.saveAndFlush(any(Logistics.class))).thenThrow(new DataIntegrityViolationException("dup"));
        assertThrows(BadRequestException.class, () -> service.ship(1L, "O50", "顺丰", null));

        when(orderService.requireByNo("O50")).thenThrow(new NotFoundException("订单不存在"));
        assertThrows(NotFoundException.class, () -> service.ship(1L, "O50", "顺丰", null));
    }

    @Test
    void merchantListAndDetailCheckOwnership() {
        Order o = order("PAID");
        o.userId = 7L;
        o.payAmount = 100L;
        o.createdAt = NOW;
        when(orderRepository.findByShopId(eq(20L), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(o), PageRequest.of(0, 20), 1));
        PageResult<Map<String, Object>> page = service.merchantList(1L, null, 1, 20);
        assertEquals(1, page.list().size());
        assertThrows(BadRequestException.class, () -> service.merchantList(1L, "UNKNOWN", 1, 20));
        assertThrows(BadRequestException.class, () -> service.merchantList(1L, null, 0, 20));

        when(orderService.requireByNo("O50")).thenReturn(o);
        when(orderService.detailMap(o, true)).thenReturn(new java.util.LinkedHashMap<>());
        Logistics l = new Logistics();
        l.company = "顺丰";
        l.trackingNo = "T1";
        l.shippedAt = NOW;
        when(logisticsRepository.findByOrderNo("O50")).thenReturn(Optional.of(l));
        Map<String, Object> detail = service.merchantDetail(1L, "O50");
        assertNotNull(detail.get("logistics"));

        when(shopService.getOwnerId(20L)).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.merchantDetail(1L, "O50"));
    }
}
