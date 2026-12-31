package com.tb.trade;

import com.tb.common.contract.NotifyCommand;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Order;
import com.tb.trade.service.ConfirmService;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConfirmServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private OrderService orderService;
    private OrderStateMachine stateMachine;
    private ShopService shopService;
    private NotificationPort notificationPort;
    private ConfirmService service;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        stateMachine = mock(OrderStateMachine.class);
        shopService = mock(ShopService.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(notificationPort);
        service = new ConfirmService(orderService, stateMachine, shopService, np, () -> NOW);
        when(shopService.getOwnerId(20L)).thenReturn(2L);
    }

    private static Order order(long userId, String status) {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O50";
        o.userId = userId;
        o.shopId = 20L;
        o.status = status;
        return o;
    }

    @Test
    void confirmSucceedsAndNotifiesBuyerAndMerchant() {
        when(orderService.requireByNo("O50")).thenReturn(order(1L, "SHIPPED"));
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);

        Map<String, Object> resp = service.confirm(1L, "O50");
        assertEquals("COMPLETED", resp.get("status"));
        assertEquals(NOW, resp.get("completedAt"));

        ArgumentCaptor<NotifyCommand> captor = ArgumentCaptor.forClass(NotifyCommand.class);
        verify(notificationPort, times(2)).notify(captor.capture());
        List<NotifyCommand> commands = captor.getAllValues();
        assertEquals(1L, commands.get(0).recipientUserId());
        assertEquals("BUYER", commands.get(0).recipientRole());
        assertEquals(2L, commands.get(1).recipientUserId());
        assertEquals("MERCHANT", commands.get(1).recipientRole());
        assertEquals("ORDER_COMPLETED", commands.get(0).eventType());
    }

    @Test
    void confirmRejectsWrongOwnerWrongStateAndCasRace() {
        when(orderService.requireByNo("O50")).thenReturn(order(2L, "SHIPPED"));
        assertThrows(ForbiddenException.class, () -> service.confirm(1L, "O50"));

        when(orderService.requireByNo("O50")).thenReturn(order(1L, "PAID"));
        assertThrows(InvalidStateException.class, () -> service.confirm(1L, "O50"));

        when(orderService.requireByNo("O50")).thenReturn(order(1L, "SHIPPED"));
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertThrows(InvalidStateException.class, () -> service.confirm(1L, "O50"));
    }

    @Test
    void autoConfirmOnlyHandlesShippedOrders() {
        when(orderService.requireByNo("O50")).thenReturn(order(1L, "PAID"));
        assertFalse(service.autoConfirm("O50"));
        verify(stateMachine, org.mockito.Mockito.never())
                .transit(anyString(), any(), any(), any(), any(), anyLong(), any());

        when(orderService.requireByNo("O50")).thenReturn(order(1L, "SHIPPED"));
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(false);
        assertFalse(service.autoConfirm("O50"));

        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        assertTrue(service.autoConfirm("O50"));
        verify(notificationPort, times(2)).notify(any(NotifyCommand.class));
    }

    @Test
    void autoConfirmStillNotifiesBuyerWhenShopOwnerLookupFails() {
        when(orderService.requireByNo("O50")).thenReturn(order(1L, "SHIPPED"));
        when(stateMachine.transit(eq("O50"), any(), any(), any(), any(), anyLong(), any())).thenReturn(true);
        when(shopService.getOwnerId(20L)).thenThrow(new RuntimeException("missing shop"));
        assertTrue(service.autoConfirm("O50"));
        verify(notificationPort, times(1)).notify(any(NotifyCommand.class));
    }
}
