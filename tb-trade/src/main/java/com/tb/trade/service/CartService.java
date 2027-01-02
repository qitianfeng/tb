package com.tb.trade.service;

import com.tb.catalog.api.SkuInfo;
import com.tb.catalog.api.SpuInfo;
import com.tb.catalog.service.ProductService;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.MoneyUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.StockShortageException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.trade.domain.CartItem;
import com.tb.trade.repository.CartItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CartService {
    private final CartItemRepository cartItemRepository;
    private final ProductService productService;
    private final ShopService shopService;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public CartService(CartItemRepository cartItemRepository, ProductService productService, ShopService shopService,
                       SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.cartItemRepository = cartItemRepository;
        this.productService = productService;
        this.shopService = shopService;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    public record CartAddRequest(String skuId, Integer quantity) {}
    public record CartUpdateRequest(Integer quantity, Boolean selected) {}
    public record CartSelectionRequest(List<String> cartItemIds, Boolean selected) {}

    @Transactional
    public Map<String, Object> add(long userId, CartAddRequest req) {
        if (req == null || req.quantity() == null) throw new BadRequestException("数量不能为空");
        int q = req.quantity();
        if (q < 1 || q > 99) throw new BadRequestException("数量需为1-99");
        long skuId = parseId(req.skuId(), "SKU ID格式不正确");
        SkuInfo sku = productService.getSku(skuId);
        if (sku == null) throw new NotFoundException("SKU不存在");
        SpuInfo spu = productService.getSpu(sku.spuId());
        if (spu == null || !"ON_SALE".equals(spu.status())) throw new NotFoundException("商品不存在或已下架");
        Shop shop = shopService.getById(spu.shopId());
        if (shop == null || !"ACTIVE".equals(shop.status)) throw new ForbiddenException("店铺未开通");
        CartItem item = cartItemRepository.findByUserIdAndSkuId(userId, skuId).orElse(null);
        int newQty = q + (item == null ? 0 : item.quantity);
        if (newQty > 99) throw new BadRequestException("数量不能超过99");
        if (sku.availableStock() < newQty) throw new StockShortageException("库存不足");
        Instant now = timeProvider.now();
        if (item == null) {
            item = new CartItem();
            item.id = idGenerator.nextId();
            item.userId = userId;
            item.skuId = skuId;
            item.quantity = newQty;
            item.selected = true;
            item.createdAt = now;
            item.updatedAt = now;
        } else {
            item.quantity = newQty;
            item.updatedAt = now;
        }
        cartItemRepository.saveAndFlush(item);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("cartItemId", Long.toString(item.id));
        resp.put("skuId", Long.toString(skuId));
        resp.put("quantity", item.quantity);
        return resp;
    }

    public Map<String, Object> list(long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        long selectedAmount = 0;
        for (CartItem item : cartItemRepository.findByUserIdOrderByUpdatedAtDescIdDesc(userId)) {
            Map<String, Object> m = view(item);
            items.add(m);
            if (Boolean.TRUE.equals(m.get("valid")) && Boolean.TRUE.equals(m.get("selected"))) {
                try {
                    selectedAmount = Math.addExact(selectedAmount, ((Number) m.get("subtotal")).longValue());
                } catch (ArithmeticException e) {
                    throw new BadRequestException("购物车金额超出范围");
                }
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("items", items);
        resp.put("selectedAmount", selectedAmount);
        return resp;
    }

    @Transactional
    public Map<String, Object> update(long userId, String cartItemIdText, CartUpdateRequest req) {
        if (req == null || (req.quantity() == null && req.selected() == null)) {
            throw new BadRequestException("至少修改数量或勾选状态之一");
        }
        long id = parseId(cartItemIdText, "购物车条目ID格式不正确");
        CartItem item = cartItemRepository.findById(id).orElseThrow(() -> new NotFoundException("购物车条目不存在"));
        if (!item.userId.equals(userId)) throw new ForbiddenException("无权操作该购物车条目");
        if (req.quantity() != null) {
            int q = req.quantity();
            if (q < 1 || q > 99) throw new BadRequestException("数量需为1-99");
            SkuInfo sku = productService.getSku(item.skuId);
            if (sku != null && sku.availableStock() < q) throw new StockShortageException("库存不足");
            item.quantity = q;
        }
        if (req.selected() != null) item.selected = req.selected();
        item.updatedAt = timeProvider.now();
        cartItemRepository.saveAndFlush(item);
        return view(item);
    }

    @Transactional
    public void delete(long userId, String cartItemIdText) {
        long id = parseId(cartItemIdText, "购物车条目ID格式不正确");
        CartItem item = cartItemRepository.findById(id).orElseThrow(() -> new NotFoundException("购物车条目不存在"));
        if (!item.userId.equals(userId)) throw new ForbiddenException("无权操作该购物车条目");
        cartItemRepository.delete(item);
    }

    @Transactional
    public Map<String, Object> selection(long userId, CartSelectionRequest req) {
        if (req == null || req.cartItemIds() == null || req.selected() == null) {
            throw new BadRequestException("参数不完整");
        }
        List<String> ids = req.cartItemIds();
        if (ids.isEmpty() || ids.size() > 100) throw new BadRequestException("购物车条目数量需为1-100");
        Set<Long> parsed = new HashSet<>();
        for (String s : ids) {
            long id = parseId(s, "购物车条目ID格式不正确");
            if (!parsed.add(id)) throw new BadRequestException("购物车条目不能重复");
        }
        List<CartItem> items = new ArrayList<>();
        for (Long id : parsed) {
            CartItem item = cartItemRepository.findById(id).orElseThrow(() -> new NotFoundException("购物车条目不存在"));
            if (!item.userId.equals(userId)) throw new ForbiddenException("无权操作该购物车条目");
            items.add(item);
        }
        Instant now = timeProvider.now();
        for (CartItem item : items) {
            item.selected = req.selected();
            item.updatedAt = now;
        }
        cartItemRepository.saveAll(items);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("updated", items.size());
        return resp;
    }

    private Map<String, Object> view(CartItem item) {
        SkuInfo sku = productService.getSku(item.skuId);
        SpuInfo spu = sku == null ? null : productService.getSpu(sku.spuId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cartItemId", Long.toString(item.id));
        m.put("skuId", Long.toString(item.skuId));
        m.put("quantity", item.quantity);
        m.put("selected", Boolean.TRUE.equals(item.selected));
        String invalidReason = null;
        boolean valid = true;
        if (sku == null || spu == null || !"ON_SALE".equals(spu.status())) {
            valid = false;
            invalidReason = "PRODUCT_OFF_SALE";
        } else {
            Shop shop = shopService.getById(spu.shopId());
            if (shop == null || !"ACTIVE".equals(shop.status)) {
                valid = false;
                invalidReason = "SHOP_INACTIVE";
            } else if (sku.availableStock() <= 0) {
                valid = false;
                invalidReason = "STOCK_EMPTY";
            } else if (sku.availableStock() < item.quantity) {
                valid = false;
                invalidReason = "STOCK_INSUFFICIENT";
            }
        }
        long subtotal = 0L;
        if (valid) {
            try {
                subtotal = MoneyUtil.multiply(sku.price(), item.quantity);
            } catch (ArithmeticException e) {
                valid = false;
                invalidReason = "AMOUNT_OVERFLOW";
            }
        }
        m.put("spuId", spu == null ? null : Long.toString(spu.spuId()));
        m.put("title", spu == null ? "" : spu.title());
        List<String> images = spu == null ? List.of() : productService.parseImages(spu.imagesJson());
        m.put("image", images.isEmpty() ? null : images.get(0));
        m.put("specText", productService.specText(item.skuId));
        m.put("price", sku == null ? 0L : sku.price());
        m.put("valid", valid);
        m.put("invalidReason", invalidReason);
        m.put("subtotal", subtotal);
        return m;
    }

    private long parseId(String text, String msg) {
        if (text == null || text.isBlank()) throw new BadRequestException(msg);
        try {
            long id = Long.parseLong(text.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (Exception e) {
            throw new BadRequestException(msg);
        }
    }
}
