package com.tb.trade;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.inventory.InventoryService;
import com.tb.catalog.service.ProductService;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.DigestUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.StockShortageException;
import com.tb.common.web.SystemException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Address;
import com.tb.trade.domain.CartItem;
import com.tb.trade.domain.IdempotencyRecord;
import com.tb.trade.domain.Order;
import com.tb.trade.domain.OrderItem;
import com.tb.trade.domain.OrderStatus;
import com.tb.trade.domain.OrderStatusLog;
import com.tb.trade.repository.AddressRepository;
import com.tb.trade.repository.CartItemRepository;
import com.tb.trade.repository.IdempotencyRepository;
import com.tb.trade.repository.OrderItemRepository;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.repository.OrderStatusLogRepository;
import com.tb.trade.service.OrderService;
import com.tb.trade.service.OrderStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
    private static final Duration TIMEOUT = Duration.ofMinutes(30);

    private OrderRepository orderRepository;
    private OrderItemRepository orderItemRepository;
    private OrderStatusLogRepository statusLogRepository;
    private AddressRepository addressRepository;
    private IdempotencyRepository idempotencyRepository;
    private CartItemRepository cartItemRepository;
    private ProductService productService;
    private ShopService shopService;
    private InventoryService inventoryService;
    private OrderStateMachine stateMachine;
    private TransactionTemplate transactionTemplate;
    private NotificationPort notificationPort;
    private OrderService service;

    private IdempotencyRecord rec;
    private Shop shop20;
    private Shop shop21;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        orderItemRepository = mock(OrderItemRepository.class);
        statusLogRepository = mock(OrderStatusLogRepository.class);
        addressRepository = mock(AddressRepository.class);
        idempotencyRepository = mock(IdempotencyRepository.class);
        cartItemRepository = mock(CartItemRepository.class);
        productService = mock(ProductService.class);
        shopService = mock(ShopService.class);
        inventoryService = mock(InventoryService.class);
        stateMachine = mock(OrderStateMachine.class);
        transactionTemplate = mock(TransactionTemplate.class);
        notificationPort = mock(NotificationPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<NotificationPort> notificationProvider = mock(ObjectProvider.class);
        when(notificationProvider.getIfAvailable()).thenReturn(notificationPort);

        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        service = new OrderService(orderRepository, orderItemRepository, statusLogRepository, addressRepository,
                idempotencyRepository, cartItemRepository, productService, shopService, inventoryService,
                stateMachine, new SnowflakeIdGenerator(1), () -> NOW, transactionTemplate,
                notificationProvider, objectMapper, TIMEOUT);

        org.mockito.Mockito.doAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        shop20 = shop(20L, 800L);
        shop21 = shop(21L, 0L);
        when(shopService.getById(20L)).thenReturn(shop20);
        when(shopService.getById(21L)).thenReturn(shop21);
        when(productService.getSku(11L)).thenReturn(new SkuInfo(11L, 10L, 1999L, 10, 0, 0));
        when(productService.getSku(13L)).thenReturn(new SkuInfo(13L, 12L, 1000L, 10, 0, 0));
        when(productService.getSpu(10L)).thenReturn(new SpuInfo(10L, 20L, 30L, "连衣裙",
                "[\"http://a/1.jpg\"]", "ON_SALE", 0, null));
        when(productService.getSpu(12L)).thenReturn(new SpuInfo(12L, 21L, 30L, "T恤",
                "[\"http://a/2.jpg\"]", "ON_SALE", 0, null));
        when(productService.specText(anyLong())).thenReturn("尺码:S");

        when(orderRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.empty());
        when(idempotencyRepository.insertIgnore(anyLong(), anyLong(), anyString(), anyString(), any(), any()))
                .thenAnswer(inv -> { rec.requestDigest = inv.getArgument(3); return 1; });
        rec = new IdempotencyRecord();
        rec.id = 1L;
        rec.userId = 1L;
        rec.idemKey = "k1";
        rec.status = "PROCESSING";
        rec.expireAt = NOW.plus(Duration.ofHours(24));
        when(idempotencyRepository.lockByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(rec));
    }

    private static Shop shop(long id, long fee) {
        Shop s = new Shop();
        s.id = id;
        s.ownerId = 9L;
        s.shopName = "店" + id;
        s.status = "ACTIVE";
        s.shippingFee = fee;
        return s;
    }

    private static OrderService.OrderCreateRequest buyNow(String skuId, int quantity, Long totalAmount) {
        return new OrderService.OrderCreateRequest("BUY_NOW", null, skuId, quantity,
                new OrderService.AddressRequest(" 张三 ", "13800000001", " 浙江 ", " 杭州 ", " 西湖 ", " 文三路1号 "),
                totalAmount);
    }

    private static OrderService.OrderCreateRequest cart(List<String> ids) {
        return new OrderService.OrderCreateRequest("CART", ids, null, null,
                new OrderService.AddressRequest("张三", "13800000001", "浙江", "杭州", "西湖", "文三路1号"), null);
    }

    @SuppressWarnings("unchecked")
    private List<Order> captureSavedOrders() {
        ArgumentCaptor<List<Order>> captor = ArgumentCaptor.forClass(List.class);
        verify(orderRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    void buyNowCreatesSingleOrderWithSnapshotAndReservation() {
        Map<String, Object> resp = service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        List<Order> orders = captureSavedOrders();
        assertEquals(1, orders.size());
        Order o = orders.get(0);
        assertEquals(1L, o.userId);
        assertEquals(20L, o.shopId);
        assertEquals("PENDING_PAYMENT", o.status);
        assertEquals(5997L, o.itemAmount);
        assertEquals(800L, o.shippingFee);
        assertEquals(6797L, o.payAmount);
        assertEquals(NOW.plus(TIMEOUT), o.payDeadline);

        verify(inventoryService).reserve(o.orderNo, 11L, 3);
        verify(orderItemRepository).save(any(OrderItem.class));
        verify(addressRepository).save(any(Address.class));
        verify(stateMachine).writeCreateLog(o, 1L);
        verify(idempotencyRepository).saveAndFlush(rec);
        assertEquals("SUCCESS", rec.status);
        assertNotNull(rec.responseSnapshot);
        assertTrue(rec.responseSnapshot.contains(o.orderNo));
        verify(notificationPort).notify(any(NotifyCommand.class));
        assertEquals(1, ((List<?>) resp.get("orders")).size());
    }

    @Test
    void cartOrderSplitsByShopMergesSameSkuAndReservesAscending() {
        CartItem c1 = cartItem(101L, 1L, 11L, 1);
        CartItem c2 = cartItem(102L, 1L, 11L, 2);
        CartItem c3 = cartItem(103L, 1L, 13L, 1);
        when(cartItemRepository.lockById(101L)).thenReturn(Optional.of(c1));
        when(cartItemRepository.lockById(102L)).thenReturn(Optional.of(c2));
        when(cartItemRepository.lockById(103L)).thenReturn(Optional.of(c3));

        service.createOrder(1L, "k1", cart(List.of("101", "102", "103")));
        List<Order> orders = captureSavedOrders();
        assertEquals(2, orders.size());
        assertEquals(20L, orders.get(0).shopId);
        assertEquals(5997L, orders.get(0).itemAmount);
        assertEquals(800L, orders.get(0).shippingFee);
        assertEquals(6797L, orders.get(0).payAmount);
        assertEquals(21L, orders.get(1).shopId);
        assertEquals(1000L, orders.get(1).itemAmount);
        assertEquals(0L, orders.get(1).shippingFee);
        assertEquals(1000L, orders.get(1).payAmount);

        InOrder order = inOrder(inventoryService);
        order.verify(inventoryService).reserve(orders.get(0).orderNo, 11L, 3);
        order.verify(inventoryService).reserve(orders.get(1).orderNo, 13L, 1);
        verify(cartItemRepository).deleteAll(List.of(c1, c2, c3));
        verify(cartItemRepository).flush();
    }

    @Test
    void totalAmountMismatchRejectsBeforeReservation() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createOrder(1L, "k1", buyNow("11", 3, 1L)));
        assertTrue(ex.getMessage().contains("金额"));
        verify(inventoryService, never()).reserve(anyString(), anyLong(), anyInt());
        verify(orderRepository, never()).saveAll(any());
    }

    @Test
    void createOrderValidatesIdempotencyKeyAndRequestBasics() {
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, null, buyNow("11", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "", buyNow("11", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "has space", buyNow("11", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "x".repeat(65), buyNow("11", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", null));

        OrderService.OrderCreateRequest badSource = new OrderService.OrderCreateRequest("OTHER", null, "11", 1,
                new OrderService.AddressRequest("张三", "13800000001", "浙江", "杭州", "西湖", "路"), null);
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", badSource));

        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", cart(null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", cart(List.of())));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", cart(List.of("1", "1"))));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", cart(List.of("abc"))));
        List<String> tooMany = new ArrayList<>();
        for (int i = 1; i <= 101; i++) tooMany.add(Integer.toString(i));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", cart(tooMany)));

        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("abc", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("0", 1, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("11", 0, null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("11", 100, null)));

        OrderService.OrderCreateRequest noAddress = new OrderService.OrderCreateRequest("BUY_NOW", null, "11", 1, null, null);
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", noAddress));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", new OrderService.OrderCreateRequest(
                "BUY_NOW", null, "11", 1,
                new OrderService.AddressRequest(" ", "13800000001", "浙江", "杭州", "西湖", "路"), null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", new OrderService.OrderCreateRequest(
                "BUY_NOW", null, "11", 1,
                new OrderService.AddressRequest("张三", "123", "浙江", "杭州", "西湖", "路"), null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", new OrderService.OrderCreateRequest(
                "BUY_NOW", null, "11", 1,
                new OrderService.AddressRequest("张三", "13800000001", "浙江", "杭州", "西湖", " "), null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", new OrderService.OrderCreateRequest(
                "BUY_NOW", null, "11", 1,
                new OrderService.AddressRequest("张三", "13800000001", "浙江", "杭州", "西湖", "x".repeat(201)), null)));
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("11", 1, -1L)));

        verify(transactionTemplate, never()).execute(any());
    }

    @Test
    void idempotentReplayReturnsSnapshotWithoutNewReservation() {
        service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        List<Order> orders = captureSavedOrders();
        String orderNo = orders.get(0).orderNo;

        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(rec));
        Map<String, Object> replay = service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> replayOrders = (List<Map<String, Object>>) replay.get("orders");
        assertEquals(orderNo, replayOrders.get(0).get("orderNo"));
        verify(orderRepository, times(1)).saveAll(any());
        verify(inventoryService, times(1)).reserve(anyString(), anyLong(), anyInt());
    }

    @Test
    void idempotencyKeyWithDifferentRequestIsRejected() {
        service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(rec));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createOrder(1L, "k1", buyNow("11", 2, 4798L)));
        assertTrue(ex.getMessage().contains("不一致"));
        verify(orderRepository, times(1)).saveAll(any());
        verify(inventoryService, times(1)).reserve(anyString(), anyLong(), anyInt());
    }

    @Test
    void expiredIdempotencyRecordIsDeletedAndRecreated() {
        IdempotencyRecord old = new IdempotencyRecord();
        old.id = 2L;
        old.userId = 1L;
        old.idemKey = "k1";
        old.status = "SUCCESS";
        old.requestDigest = "old";
        old.responseSnapshot = "{\"orders\":[]}";
        old.expireAt = NOW.minus(Duration.ofMinutes(1));
        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(old));
        IdempotencyRecord fresh = new IdempotencyRecord();
        fresh.id = 3L;
        fresh.userId = 1L;
        fresh.idemKey = "k1";
        fresh.status = "PROCESSING";
        fresh.expireAt = NOW.plus(Duration.ofHours(24));
        when(idempotencyRepository.lockByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(fresh));

        service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        verify(idempotencyRepository).delete(old);
        verify(idempotencyRepository).insertIgnore(anyLong(), eq(1L), eq("k1"), anyString(), any(), any());
        verify(orderRepository).saveAll(any());
        assertEquals("SUCCESS", fresh.status);
    }

    @Test
    void insertIgnoreRaceWithExistingSuccessOrConflict() {
        String digest = DigestUtil.sha256Hex(
                "source=BUY_NOW;skuId=11;quantity=3;address=张三|13800000001|浙江|杭州|西湖|文三路1号;totalAmount=6797");
        IdempotencyRecord existing = new IdempotencyRecord();
        existing.id = 5L;
        existing.userId = 1L;
        existing.idemKey = "k1";
        existing.requestDigest = digest;
        existing.status = "SUCCESS";
        existing.responseSnapshot = "{\"orders\":[]}";
        existing.expireAt = NOW.plus(Duration.ofHours(24));
        when(idempotencyRepository.insertIgnore(anyLong(), anyLong(), anyString(), anyString(), any(), any())).thenReturn(0);
        when(idempotencyRepository.lockByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(existing));

        Map<String, Object> replay = service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        assertTrue(((List<?>) replay.get("orders")).isEmpty());
        verify(inventoryService, never()).reserve(anyString(), anyLong(), anyInt());

        existing.requestDigest = "different";
        assertThrows(BadRequestException.class, () -> service.createOrder(1L, "k1", buyNow("11", 3, 6797L)));
    }

    @Test
    void amountOverflowIsRejectedBeforeReservation() {
        when(productService.getSku(11L)).thenReturn(new SkuInfo(11L, 10L, Long.MAX_VALUE, 10, 0, 0));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createOrder(1L, "k1", buyNow("11", 2, null)));
        assertTrue(ex.getMessage().contains("金额"));
        verify(inventoryService, never()).reserve(anyString(), anyLong(), anyInt());
        verify(orderRepository, never()).saveAll(any());
    }

    @Test
    void freshProcessingIdempotencyRecordIsNotTakenOver() {
        String digest = DigestUtil.sha256Hex(
                "source=BUY_NOW;skuId=11;quantity=3;address=张三|13800000001|浙江|杭州|西湖|文三路1号;totalAmount=6797");
        IdempotencyRecord fresh = new IdempotencyRecord();
        fresh.id = 7L;
        fresh.userId = 1L;
        fresh.idemKey = "k1";
        fresh.requestDigest = digest;
        fresh.status = "PROCESSING";
        fresh.expireAt = NOW.plus(Duration.ofHours(24));
        fresh.updatedAt = NOW.minus(Duration.ofMinutes(1));
        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(fresh));
        when(idempotencyRepository.lockByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(fresh));
        assertThrows(InvalidStateException.class, () -> service.createOrder(1L, "k1", buyNow("11", 3, 6797L)));
        verify(orderRepository, never()).saveAll(any());
        verify(inventoryService, never()).reserve(anyString(), anyLong(), anyInt());
    }

    @Test
    void staleProcessingIdempotencyRecordIsTakenOver() {
        String digest = DigestUtil.sha256Hex(
                "source=BUY_NOW;skuId=11;quantity=3;address=张三|13800000001|浙江|杭州|西湖|文三路1号;totalAmount=6797");
        IdempotencyRecord stale = new IdempotencyRecord();
        stale.id = 8L;
        stale.userId = 1L;
        stale.idemKey = "k1";
        stale.requestDigest = digest;
        stale.status = "PROCESSING";
        stale.expireAt = NOW.plus(Duration.ofHours(24));
        stale.updatedAt = NOW.minus(Duration.ofMinutes(6));
        when(idempotencyRepository.findByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(stale));
        when(idempotencyRepository.lockByUserIdAndIdemKey(1L, "k1")).thenReturn(Optional.of(stale));
        service.createOrder(1L, "k1", buyNow("11", 3, 6797L));
        verify(orderRepository).saveAll(any());
        assertEquals("SUCCESS", stale.status);
    }

    @Test
    void stockShortagePropagatesAndNoOrderIsSaved() {
        org.mockito.Mockito.doThrow(new StockShortageException("库存不足"))
                .when(inventoryService).reserve(anyString(), eq(11L), eq(3));
        assertThrows(StockShortageException.class, () -> service.createOrder(1L, "k1", buyNow("11", 3, 6797L)));
        verify(orderRepository, never()).saveAll(any());
        verify(idempotencyRepository, never()).saveAndFlush(any());
    }

    @Test
    void cartOwnershipAndResourceErrors() {
        when(cartItemRepository.lockById(101L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.createOrder(1L, "k1", cart(List.of("101"))));

        when(cartItemRepository.lockById(102L)).thenReturn(Optional.of(cartItem(102L, 2L, 11L, 1)));
        assertThrows(ForbiddenException.class, () -> service.createOrder(1L, "k1", cart(List.of("102"))));

        when(productService.getSku(99L)).thenReturn(null);
        assertThrows(NotFoundException.class, () -> service.createOrder(1L, "k1", buyNow("99", 1, null)));

        when(productService.getSku(12L)).thenReturn(new SkuInfo(12L, 11L, 500L, 10, 0, 0));
        when(productService.getSpu(11L)).thenReturn(new SpuInfo(11L, 20L, 30L, "下架", "[]", "OFF_SALE", 0, null));
        assertThrows(NotFoundException.class, () -> service.createOrder(1L, "k1", buyNow("12", 1, null)));

        when(shopService.getById(20L)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> service.createOrder(1L, "k1", buyNow("11", 1, null)));
        Shop inactive = shop(20L, 800L);
        inactive.status = "REJECTED";
        when(shopService.getById(20L)).thenReturn(inactive);
        assertThrows(ForbiddenException.class, () -> service.createOrder(1L, "k1", buyNow("11", 1, null)));
        verify(orderRepository, never()).saveAll(any());
    }

    @Test
    void pessimisticLockRetriesOnceThenFails() {
        org.mockito.Mockito.doThrow(new PessimisticLockingFailureException("lock"))
                .when(transactionTemplate).execute(any());
        assertThrows(SystemException.class, () -> service.createOrder(1L, "k1", buyNow("11", 1, null)));
        verify(transactionTemplate, times(2)).execute(any());
    }

    @Test
    void pessimisticLockRetrySucceedsOnSecondAttempt() {
        org.mockito.Mockito.reset(transactionTemplate);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.doAnswer(inv -> {
            if (calls.incrementAndGet() == 1) throw new PessimisticLockingFailureException("lock");
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        }).when(transactionTemplate).execute(any());
        service.createOrder(1L, "k1", buyNow("11", 1, 2799L));
        verify(transactionTemplate, times(2)).execute(any());
        verify(orderRepository).saveAll(any());
    }

    @Test
    void listDetailAndStatusHelpers() {
        Order o = new Order();
        o.id = 50L;
        o.orderNo = "O50";
        o.userId = 1L;
        o.shopId = 20L;
        o.status = "PAID";
        o.payAmount = 6797L;
        o.itemAmount = 5997L;
        o.shippingFee = 800L;
        o.createdAt = NOW;
        o.payDeadline = NOW.plus(TIMEOUT);
        when(orderRepository.findByUserId(eq(1L), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(o), PageRequest.of(0, 20), 1));
        when(shopService.getShopName(20L)).thenReturn("店20");
        when(orderItemRepository.countByOrderId(50L)).thenReturn(2L);

        PageResult<Map<String, Object>> page = service.list(1L, null, 1, 20);
        assertEquals(1, page.list().size());
        assertEquals("店20", page.list().get(0).get("shopName"));
        assertEquals(2L, page.list().get(0).get("itemCount"));
        assertThrows(BadRequestException.class, () -> service.list(1L, "UNKNOWN", 1, 20));
        assertThrows(BadRequestException.class, () -> service.list(1L, null, 0, 20));

        when(orderRepository.findByOrderNo("O50")).thenReturn(Optional.of(o));
        when(orderItemRepository.findByOrderIdOrderByIdAsc(50L)).thenReturn(List.of());
        when(addressRepository.findByOrderId(50L)).thenReturn(Optional.of(new Address()));
        OrderStatusLog log = new OrderStatusLog();
        log.actorId = 0L;
        when(statusLogRepository.findByOrderNoOrderByCreatedAtAscIdAsc("O50")).thenReturn(List.of(log));
        Map<String, Object> detail = service.detail(1L, "O50");
        assertEquals("O50", detail.get("orderNo"));
        assertNotNull(detail.get("address"));
        assertEquals(1, ((List<?>) detail.get("statusLogs")).size());
        assertThrows(ForbiddenException.class, () -> service.detail(2L, "O50"));
        assertThrows(NotFoundException.class, () -> service.detail(1L, "NOPE"));

        assertTrue(service.isValidStatus("PAID"));
        assertTrue(service.isValidStatus("REFUNDED"));
        assertTrue(!service.isValidStatus("UNKNOWN"));
        assertTrue(!service.isValidStatus(null));
    }

    private static CartItem cartItem(long id, long userId, long skuId, int qty) {
        CartItem c = new CartItem();
        c.id = id;
        c.userId = userId;
        c.skuId = skuId;
        c.quantity = qty;
        c.selected = true;
        return c;
    }
}
