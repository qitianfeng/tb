package com.tb.trade.service;

import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.*;
import com.tb.trade.repository.LogisticsRepository;
import com.tb.trade.repository.OrderRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ShipService {
    private final ShopService shopService;
    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final LogisticsRepository logisticsRepository;
    private final OrderStateMachine stateMachine;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final ObjectProvider<NotificationPort> notificationPort;

    public ShipService(ShopService shopService, OrderService orderService, OrderRepository orderRepository,
                       LogisticsRepository logisticsRepository, OrderStateMachine stateMachine,
                       SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                       ObjectProvider<NotificationPort> notificationPort) {
        this.shopService = shopService;
        this.orderService = orderService;
        this.orderRepository = orderRepository;
        this.logisticsRepository = logisticsRepository;
        this.stateMachine = stateMachine;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.notificationPort = notificationPort;
    }

    public PageResult<Map<String, Object>> merchantList(long userId, String status, int page, int size) {
        Shop shop = shopService.requireActiveByOwner(userId);
        PageValidator.validate(page, size);
        if (status != null && !status.isBlank() && !orderService.isValidStatus(status)) {
            throw new BadRequestException("订单状态参数非法");
        }
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Order> result = (status == null || status.isBlank())
                ? orderRepository.findByShopId(shop.id, pr)
                : orderRepository.findByShopIdAndStatus(shop.id, status, pr);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Order o : result.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderNo", o.orderNo);
            m.put("shopId", Long.toString(o.shopId));
            m.put("userId", Long.toString(o.userId));
            m.put("status", o.status);
            m.put("payAmount", o.payAmount);
            m.put("createdAt", o.createdAt);
            m.put("payDeadline", o.payDeadline);
            list.add(m);
        }
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    public Map<String, Object> merchantDetail(long userId, String orderNo) {
        shopService.requireActiveByOwner(userId);
        Order order = orderService.requireByNo(orderNo);
        if (shopService.getOwnerId(order.shopId) != userId) throw new ForbiddenException("无权访问该订单");
        Map<String, Object> m = orderService.detailMap(order, true);
        Logistics logistics = logisticsRepository.findByOrderNo(orderNo).orElse(null);
        if (logistics != null) {
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("company", logistics.company);
            lm.put("trackingNo", logistics.trackingNo);
            lm.put("shippedAt", logistics.shippedAt);
            m.put("logistics", lm);
        } else {
            m.put("logistics", null);
        }
        return m;
    }

    @Transactional
    public Map<String, Object> ship(long userId, String orderNo, String company, String trackingNo) {
        Shop shop = shopService.requireActiveByOwner(userId);
        String comp = company == null ? "" : company.trim();
        if (comp.isEmpty() || comp.length() > 32) throw new BadRequestException("物流公司需为1-32个字符");
        String tracking = trackingNo == null ? null : trackingNo.trim();
        if (tracking != null && (tracking.isEmpty() || tracking.length() > 64)) {
            throw new BadRequestException("运单号需为1-64个字符");
        }
        Order order = orderService.requireByNo(orderNo);
        if (!order.shopId.equals(shop.id)) throw new ForbiddenException("无权操作该订单");
        if (!OrderStatus.PAID.name().equals(order.status)) {
            throw new InvalidStateException("仅已支付订单可发货");
        }
        if (tracking == null) tracking = "MOCK" + idGenerator.nextString();
        if (logisticsRepository.existsByTrackingNo(tracking)) throw new BadRequestException("运单号已存在");
        Instant now = timeProvider.now();
        boolean ok = stateMachine.transit(orderNo, OrderStatus.PAID, OrderStatus.SHIPPED,
                OrderAction.SHIP, ActorType.MERCHANT, userId, null);
        if (!ok) throw new InvalidStateException("订单状态已变化，请重试");
        Logistics logistics = new Logistics();
        logistics.id = idGenerator.nextId();
        logistics.orderId = order.id;
        logistics.orderNo = order.orderNo;
        logistics.shopId = order.shopId;
        logistics.company = comp;
        logistics.trackingNo = tracking;
        logistics.shippedAt = now;
        logistics.createdAt = now;
        try {
            logisticsRepository.saveAndFlush(logistics);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("运单号已存在");
        }
        NotificationPort np = notificationPort.getIfAvailable();
        if (np != null) {
            np.notify(new NotifyCommand("ORDER_SHIPPED", "ORDER", orderNo, order.userId, "BUYER",
                    "订单已发货：" + orderNo, "订单 " + orderNo + " 已发货，物流公司 " + comp + "，运单号 " + tracking,
                    List.of(Channel.IN_APP, Channel.SMS), "ORDER_SHIPPED",
                    Map.of("orderNo", orderNo, "trackingNo", tracking), now));
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("orderNo", orderNo);
        resp.put("status", OrderStatus.SHIPPED.name());
        resp.put("shippedAt", now);
        resp.put("logisticsCompany", comp);
        resp.put("trackingNo", tracking);
        return resp;
    }
}
