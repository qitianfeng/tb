package com.tb.shop.service;

import com.tb.common.contract.AuditCommand;
import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.AuditPort;
import com.tb.common.spi.CategoryLookupPort;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.JsonUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.InvalidStateException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.shop.domain.Shop;
import com.tb.shop.domain.ShopAuditLog;
import com.tb.shop.repository.ShopAuditLogRepository;
import com.tb.shop.repository.ShopRepository;
import com.tb.user.service.UserService;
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
import java.util.regex.Pattern;

@Service
public class ShopService {
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    private final ShopRepository shopRepository;
    private final ShopAuditLogRepository auditLogRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final UserService userService;
    private final ObjectProvider<CategoryLookupPort> categoryPort;
    private final ObjectProvider<NotificationPort> notificationPort;
    private final ObjectProvider<AuditPort> auditPort;

    public ShopService(ShopRepository shopRepository, ShopAuditLogRepository auditLogRepository,
                       SnowflakeIdGenerator idGenerator, TimeProvider timeProvider, UserService userService,
                       ObjectProvider<CategoryLookupPort> categoryPort,
                       ObjectProvider<NotificationPort> notificationPort,
                       ObjectProvider<AuditPort> auditPort) {
        this.shopRepository = shopRepository;
        this.auditLogRepository = auditLogRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.userService = userService;
        this.categoryPort = categoryPort;
        this.notificationPort = notificationPort;
        this.auditPort = auditPort;
    }

    public record ShopApplyRequest(String shopName, String mainCategoryId, String contactName, String contactPhone) {}

    @Transactional
    public Map<String, Object> apply(long userId, ShopApplyRequest req) {
        String name = validate(req);
        long categoryId = parseCategory(req.mainCategoryId());
        if (shopRepository.existsByOwnerId(userId)) {
            throw new BadRequestException("每个账号只能拥有一个店铺");
        }
        if (shopRepository.existsByShopName(name)) {
            throw new BadRequestException("店铺名已被占用");
        }
        CategoryLookupPort cp = categoryPort.getIfAvailable();
        if (cp != null) {
            if (!cp.exists(categoryId)) throw new NotFoundException("类目不存在");
            if (!cp.existsAndEnabled(categoryId)) throw new BadRequestException("类目已停用");
        }
        Instant now = timeProvider.now();
        Shop shop = new Shop();
        shop.id = idGenerator.nextId();
        shop.ownerId = userId;
        shop.shopName = name;
        shop.mainCategoryId = categoryId;
        shop.contactName = req.contactName().trim();
        shop.contactPhone = req.contactPhone();
        shop.status = "PENDING_REVIEW";
        shop.shippingFee = 0L;
        shop.createdAt = now;
        shop.updatedAt = now;
        try {
            shopRepository.saveAndFlush(shop);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("店铺已存在或店铺名已被占用");
        }
        notifyShop(shop, "SHOP_SUBMITTED", "店铺入驻已提交", "店铺 " + shop.shopName + " 已提交入驻申请，等待平台审核", 1);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("shopId", Long.toString(shop.id));
        resp.put("status", shop.status);
        return resp;
    }

    public Shop requireMine(long userId) {
        return shopRepository.findByOwnerId(userId).orElseThrow(() -> new NotFoundException("店铺不存在"));
    }

    public Map<String, Object> mine(long userId) {
        Shop shop = requireMine(userId);
        return toDetail(shop);
    }

    @Transactional
    public Map<String, Object> resubmit(long userId, ShopApplyRequest req) {
        String name = validate(req);
        long categoryId = parseCategory(req.mainCategoryId());
        Shop shop = requireMine(userId);
        if (!"REJECTED".equals(shop.status)) {
            throw new InvalidStateException("仅驳回状态的店铺可重新提交");
        }
        CategoryLookupPort cp = categoryPort.getIfAvailable();
        if (cp != null) {
            if (!cp.exists(categoryId)) throw new NotFoundException("类目不存在");
            if (!cp.existsAndEnabled(categoryId)) throw new BadRequestException("类目已停用");
        }
        if (!shop.shopName.equals(name) && shopRepository.existsByShopName(name)) {
            throw new BadRequestException("店铺名已被占用");
        }
        int updated = shopRepository.resubmit(shop.id, name, categoryId, req.contactName().trim(), req.contactPhone(), timeProvider.now());
        if (updated == 0) throw new InvalidStateException("店铺状态已变化，请重试");
        long version = auditLogRepository.countByShopId(shop.id) + 1;
        Shop fresh = shopRepository.findById(shop.id).orElseThrow();
        notifyShop(fresh, "SHOP_SUBMITTED", "店铺入驻已重新提交", "店铺 " + fresh.shopName + " 已重新提交入驻申请", version);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("shopId", Long.toString(fresh.id));
        resp.put("status", fresh.status);
        return resp;
    }

    @Transactional
    public Map<String, Object> updateShipping(long userId, Long shippingFee) {
        if (shippingFee == null || shippingFee < 0 || shippingFee > 99999) {
            throw new BadRequestException("运费需为0-99999分的整数");
        }
        Shop shop = requireActiveByOwner(userId);
        int updated = shopRepository.updateShippingFee(shop.id, shippingFee, timeProvider.now());
        if (updated == 0) throw new InvalidStateException("店铺未开通");
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("shopId", Long.toString(shop.id));
        resp.put("shippingFee", shippingFee);
        return resp;
    }

    public Shop requireActiveByOwner(long userId) {
        Shop shop = shopRepository.findByOwnerId(userId).orElseThrow(() -> new ForbiddenException("店铺未开通"));
        if (!"ACTIVE".equals(shop.status)) throw new ForbiddenException("店铺未开通");
        return shop;
    }

    public Shop requireActiveById(long shopId) {
        Shop shop = shopRepository.findById(shopId).orElseThrow(() -> new NotFoundException("店铺不存在"));
        if (!"ACTIVE".equals(shop.status)) throw new ForbiddenException("店铺未开通");
        return shop;
    }

    public Shop getById(long shopId) {
        return shopRepository.findById(shopId).orElse(null);
    }

    public boolean isActive(long shopId) {
        Shop s = shopRepository.findById(shopId).orElse(null);
        return s != null && "ACTIVE".equals(s.status);
    }

    public long getOwnerId(long shopId) {
        Shop s = shopRepository.findById(shopId).orElseThrow(() -> new NotFoundException("店铺不存在"));
        return s.ownerId;
    }

    public String getShopName(long shopId) {
        return shopRepository.findById(shopId).map(s -> s.shopName).orElse("");
    }

    public long getShippingFee(long shopId) {
        return shopRepository.findById(shopId).map(s -> s.shippingFee).orElse(0L);
    }

    public PageResult<Map<String, Object>> adminList(String status, int page, int size) {
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Shop> result = (status == null || status.isBlank())
                ? shopRepository.findAll(pr)
                : shopRepository.findByStatus(status, pr);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Shop s : result.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("shopId", Long.toString(s.id));
            m.put("shopName", s.shopName);
            m.put("ownerId", Long.toString(s.ownerId));
            m.put("mainCategoryId", Long.toString(s.mainCategoryId));
            m.put("status", s.status);
            m.put("createdAt", s.createdAt);
            list.add(m);
        }
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    public Map<String, Object> adminDetail(long shopId) {
        Shop shop = shopRepository.findById(shopId).orElseThrow(() -> new NotFoundException("店铺不存在"));
        Map<String, Object> m = toDetail(shop);
        List<Map<String, Object>> history = new ArrayList<>();
        for (ShopAuditLog l : auditLogRepository.findByShopIdOrderByCreatedAtDescIdDesc(shopId)) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("auditorId", Long.toString(l.auditorId));
            h.put("approved", l.approved);
            h.put("reason", l.reason);
            h.put("createdAt", l.createdAt);
            history.add(h);
        }
        m.put("auditHistory", history);
        return m;
    }

    @Transactional
    public Map<String, Object> audit(long adminId, long shopId, Boolean approved, String reason) {
        if (approved == null) throw new BadRequestException("approved 不能为空");
        String trimmedReason = reason == null ? null : reason.trim();
        if (!approved && (trimmedReason == null || trimmedReason.isEmpty() || trimmedReason.length() > 200)) {
            throw new BadRequestException("驳回理由需为1-200个字符");
        }
        Shop shop = shopRepository.findById(shopId).orElseThrow(() -> new NotFoundException("店铺不存在"));
        if (!"PENDING_REVIEW".equals(shop.status)) {
            throw new InvalidStateException("仅待审核店铺可审核");
        }
        Instant now = timeProvider.now();
        int updated = approved
                ? shopRepository.approve(shopId, adminId, now)
                : shopRepository.reject(shopId, adminId, trimmedReason, now);
        if (updated == 0) throw new InvalidStateException("店铺状态已变化，请重试");
        ShopAuditLog log = new ShopAuditLog();
        log.id = idGenerator.nextId();
        log.shopId = shopId;
        log.auditorId = adminId;
        log.approved = approved;
        log.reason = approved ? null : trimmedReason;
        log.createdAt = now;
        auditLogRepository.save(log);
        if (approved) {
            userService.grantRole(shop.ownerId, "MERCHANT");
        }
        AuditPort ap = auditPort.getIfAvailable();
        if (ap != null) {
            ap.record(new AuditCommand(adminId, "PLATFORM_ADMIN", "SHOP_AUDIT", "SHOP", Long.toString(shopId),
                    approved ? "APPROVED" : "REJECTED",
                    JsonUtil.reasonDetail(approved ? "" : trimmedReason)));
        }
        Shop fresh = shopRepository.findById(shopId).orElse(shop);
        if (approved) {
            notifyShop(fresh, "SHOP_APPROVED", "店铺审核通过", "店铺 " + fresh.shopName + " 已通过审核", 0);
        } else {
            notifyShop(fresh, "SHOP_REJECTED", "店铺审核未通过", "店铺 " + fresh.shopName + " 审核未通过：" + trimmedReason, 0);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("shopId", Long.toString(shopId));
        resp.put("status", approved ? "ACTIVE" : "REJECTED");
        return resp;
    }

    private String validate(ShopApplyRequest req) {
        if (req == null) throw new BadRequestException("请求体不能为空");
        String name = req.shopName() == null ? "" : req.shopName().trim();
        if (name.isEmpty() || name.length() > 30) throw new BadRequestException("店铺名需为1-30个字符");
        if (req.mainCategoryId() == null || req.mainCategoryId().isBlank()) throw new BadRequestException("主营类目不能为空");
        String contactName = req.contactName() == null ? "" : req.contactName().trim();
        if (contactName.isEmpty() || contactName.length() > 20) throw new BadRequestException("联系人需为1-20个字符");
        if (req.contactPhone() == null || !PHONE.matcher(req.contactPhone()).matches()) {
            throw new BadRequestException("联系人手机号格式不正确");
        }
        return name;
    }

    private long parseCategory(String value) {
        try {
            long id = Long.parseLong(value.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException("类目ID格式不正确");
        }
    }

    private void notifyShop(Shop shop, String event, String title, String content, long version) {
        NotificationPort np = notificationPort.getIfAvailable();
        if (np == null) return;
        String bizNo = "SHOP_SUBMITTED".equals(event) ? shop.id + ":v" + Math.max(1, version) : Long.toString(shop.id);
        np.notify(new NotifyCommand(event, "SHOP", bizNo, shop.ownerId, "BUYER", title, content,
                List.of(Channel.IN_APP), null, Map.of("shopId", Long.toString(shop.id)), timeProvider.now()));
    }

    private Map<String, Object> toDetail(Shop shop) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shopId", Long.toString(shop.id));
        m.put("shopName", shop.shopName);
        m.put("mainCategoryId", Long.toString(shop.mainCategoryId));
        m.put("contactName", shop.contactName);
        m.put("contactPhone", shop.contactPhone);
        m.put("status", shop.status);
        m.put("shippingFee", shop.shippingFee);
        m.put("rejectReason", shop.rejectReason);
        m.put("auditedAt", shop.auditedAt);
        return m;
    }
}
