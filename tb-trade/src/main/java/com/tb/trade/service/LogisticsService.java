package com.tb.trade.service;

import com.tb.common.spi.TimeProvider;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.Logistics;
import com.tb.trade.domain.Order;
import com.tb.trade.repository.LogisticsRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LogisticsService {
    private final OrderService orderService;
    private final ShopService shopService;
    private final LogisticsRepository logisticsRepository;
    private final TimeProvider timeProvider;
    private final double speedFactor;

    public LogisticsService(OrderService orderService, ShopService shopService, LogisticsRepository logisticsRepository,
                            TimeProvider timeProvider,
                            @Value("${tb.logistics.speed-factor:1}") double speedFactor) {
        if (speedFactor <= 0) throw new IllegalStateException("tb.logistics.speed-factor must be > 0");
        this.orderService = orderService;
        this.shopService = shopService;
        this.logisticsRepository = logisticsRepository;
        this.timeProvider = timeProvider;
        this.speedFactor = speedFactor;
    }

    public Map<String, Object> forBuyer(long userId, String orderNo) {
        Order order = orderService.requireByNo(orderNo);
        boolean owner = order.userId.equals(userId);
        if (!owner) {
            Shop shop = shopService.getById(order.shopId);
            if (shop == null || !shop.ownerId.equals(userId)) throw new ForbiddenException("无权查看该物流");
        }
        return build(orderNo);
    }

    public Map<String, Object> forMerchant(long userId, String orderNo) {
        shopService.requireActiveByOwner(userId);
        Order order = orderService.requireByNo(orderNo);
        if (shopService.getOwnerId(order.shopId) != userId) throw new ForbiddenException("无权查看该物流");
        return build(orderNo);
    }

    private Map<String, Object> build(String orderNo) {
        Logistics logistics = logisticsRepository.findByOrderNo(orderNo)
                .orElseThrow(() -> new NotFoundException("物流不存在"));
        Instant now = timeProvider.now();
        int[] hours = {0, 12, 36, 60};
        String[] statuses = {"COLLECTED", "IN_TRANSIT", "DELIVERING", "SIGNED"};
        String[] descriptions = {"已揽收", "运输中", "派送中", "已签收"};
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (int i = 0; i < hours.length; i++) {
            long offsetMillis = (long) (hours[i] * 3600L * 1000L / speedFactor);
            Instant t = logistics.shippedAt.plusMillis(offsetMillis);
            if (t.isAfter(now)) break;
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("status", statuses[i]);
            n.put("description", descriptions[i]);
            n.put("time", t);
            nodes.add(n);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("orderNo", orderNo);
        resp.put("company", logistics.company);
        resp.put("trackingNo", logistics.trackingNo);
        resp.put("shippedAt", logistics.shippedAt);
        resp.put("nodes", nodes);
        return resp;
    }
}
