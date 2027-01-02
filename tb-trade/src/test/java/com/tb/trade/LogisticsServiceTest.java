package com.tb.trade;

import com.tb.common.spi.TimeProvider;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Logistics;
import com.tb.trade.domain.Order;
import com.tb.trade.repository.LogisticsRepository;
import com.tb.trade.service.LogisticsService;
import com.tb.trade.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LogisticsServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private OrderService orderService;
    private ShopService shopService;
    private LogisticsRepository logisticsRepository;
    private TimeProvider time;
    private LogisticsService service;
    private Order order;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        shopService = mock(ShopService.class);
        logisticsRepository = mock(LogisticsRepository.class);
        time = () -> NOW;
        service = new LogisticsService(orderService, shopService, logisticsRepository, time, 1.0);
        order = new Order();
        order.id = 50L;
        order.orderNo = "O50";
        order.userId = 1L;
        order.shopId = 20L;
        when(orderService.requireByNo("O50")).thenReturn(order);
        when(shopService.getOwnerId(20L)).thenReturn(2L);
    }

    private void logistics(Instant shippedAt) {
        Logistics l = new Logistics();
        l.orderNo = "O50";
        l.company = "顺丰";
        l.trackingNo = "T1";
        l.shippedAt = shippedAt;
        when(logisticsRepository.findByOrderNo("O50")).thenReturn(Optional.of(l));
    }

    @Test
    void rejectsNonPositiveSpeedFactor() {
        assertThrows(IllegalStateException.class,
                () -> new LogisticsService(orderService, shopService, logisticsRepository, time, 0));
        assertThrows(IllegalStateException.class,
                () -> new LogisticsService(orderService, shopService, logisticsRepository, time, -1));
    }

    @Test
    void buildsNodesOnlyUpToCurrentTime() {
        logistics(NOW.minusSeconds(13 * 3600));
        Map<String, Object> resp = service.forBuyer(1L, "O50");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) resp.get("nodes");
        assertEquals(2, nodes.size());
        assertEquals("COLLECTED", nodes.get(0).get("status"));
        assertEquals("IN_TRANSIT", nodes.get(1).get("status"));
        assertEquals(NOW.minusSeconds(13 * 3600), nodes.get(0).get("time"));
        assertEquals(NOW.minusSeconds(3600), nodes.get(1).get("time"));
        assertEquals("顺丰", resp.get("company"));
        assertEquals("T1", resp.get("trackingNo"));
    }

    @Test
    void speedFactorAcceleratesTimelineToAllFourNodes() {
        LogisticsService fast = new LogisticsService(orderService, shopService, logisticsRepository, time, 12.0);
        logistics(NOW.minusSeconds(13 * 3600));
        Map<String, Object> resp = fast.forBuyer(1L, "O50");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) resp.get("nodes");
        assertEquals(4, nodes.size());
        assertEquals("SIGNED", nodes.get(3).get("status"));
        assertEquals("已签收", nodes.get(3).get("description"));
        assertEquals(NOW.minusSeconds(13 * 3600).plusSeconds(5 * 3600), nodes.get(3).get("time"));
    }

    @Test
    void nodeBoundariesForFutureAndExactShippedTime() {
        logistics(NOW.plusSeconds(1));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> none = (List<Map<String, Object>>) service.forBuyer(1L, "O50").get("nodes");
        assertTrue(none.isEmpty());

        logistics(NOW);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> one = (List<Map<String, Object>>) service.forBuyer(1L, "O50").get("nodes");
        assertEquals(1, one.size());
    }

    @Test
    void buyerNotOwnerIsForbidden() {
        logistics(NOW);
        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> service.forBuyer(3L, "O50"));
    }

    @Test
    void merchantViewRequiresActiveShopAndOwnership() {
        logistics(NOW);
        when(shopService.requireActiveByOwner(2L)).thenReturn(new Shop());
        assertEquals("O50", service.forMerchant(2L, "O50").get("orderNo"));
        verify(shopService).requireActiveByOwner(2L);

        when(shopService.getOwnerId(20L)).thenReturn(3L);
        assertThrows(ForbiddenException.class, () -> service.forMerchant(2L, "O50"));
        assertThrows(ForbiddenException.class, () -> service.forBuyer(2L, "O50"));

        when(shopService.getOwnerId(20L)).thenReturn(2L);
        when(logisticsRepository.findByOrderNo("O50")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.forMerchant(2L, "O50"));
    }
}
