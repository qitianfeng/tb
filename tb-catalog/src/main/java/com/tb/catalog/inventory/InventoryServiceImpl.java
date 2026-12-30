package com.tb.catalog.inventory;

import com.tb.catalog.domain.Sku;
import com.tb.catalog.domain.StockFlow;
import com.tb.catalog.repository.SkuRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.catalog.repository.StockFlowRepository;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.StockShortageException;
import com.tb.common.web.SystemException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class InventoryServiceImpl implements InventoryService {
    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);
    private final SkuRepository skuRepository;
    private final SpuRepository spuRepository;
    private final StockFlowRepository stockFlowRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public InventoryServiceImpl(SkuRepository skuRepository, SpuRepository spuRepository,
                                StockFlowRepository stockFlowRepository, SnowflakeIdGenerator idGenerator,
                                TimeProvider timeProvider) {
        this.skuRepository = skuRepository;
        this.spuRepository = spuRepository;
        this.stockFlowRepository = stockFlowRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    @Override
    public void reserve(String orderNo, long skuId, int quantity) {
        if (stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType(orderNo, skuId, "RESERVE")) return;
        Instant now = timeProvider.now();
        int updated = skuRepository.reserve(skuId, quantity, now);
        if (updated == 0) throw new StockShortageException("库存不足");
        Sku sku = skuRepository.findById(skuId).orElseThrow(() -> new SystemException("库存数据异常"));
        writeFlow(sku, "RESERVE", quantity, "ORDER", orderNo, "ORDER_RESERVE", now);
    }

    @Override
    public void confirmSale(String paymentNo, long skuId, int quantity) {
        if (stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType(paymentNo, skuId, "SALE")) return;
        Instant now = timeProvider.now();
        int updated = skuRepository.confirmSale(skuId, quantity, now);
        if (updated == 0) {
            log.error("confirmSale guard failed paymentNo={} skuId={} qty={}", paymentNo, skuId, quantity);
            throw new SystemException("库存确认失败");
        }
        Sku sku = skuRepository.findById(skuId).orElseThrow(() -> new SystemException("库存数据异常"));
        writeFlow(sku, "SALE", quantity, "PAYMENT", paymentNo, "PAY_CONFIRM", now);
        spuRepository.incrementSoldCount(sku.spuId, quantity, now);
    }

    @Override
    public void release(String orderNo, long skuId, int quantity) {
        if (stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType(orderNo, skuId, "RELEASE")) return;
        Instant now = timeProvider.now();
        int updated = skuRepository.release(skuId, quantity, now);
        if (updated == 0) {
            log.error("release guard failed orderNo={} skuId={} qty={}", orderNo, skuId, quantity);
            throw new SystemException("库存释放失败");
        }
        Sku sku = skuRepository.findById(skuId).orElseThrow(() -> new SystemException("库存数据异常"));
        writeFlow(sku, "RELEASE", -quantity, "ORDER", orderNo, "TIMEOUT_RELEASE", now);
    }

    @Override
    public void restock(String refundNo, long skuId, int quantity, boolean restockRequired) {
        if (!restockRequired) return;
        if (stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType(refundNo, skuId, "RESTOCK")) return;
        Instant now = timeProvider.now();
        int updated = skuRepository.restock(skuId, quantity, now);
        if (updated == 0) {
            log.error("restock guard failed refundNo={} skuId={} qty={}", refundNo, skuId, quantity);
            throw new SystemException("库存回补失败");
        }
        Sku sku = skuRepository.findById(skuId).orElseThrow(() -> new SystemException("库存数据异常"));
        writeFlow(sku, "RESTOCK", -quantity, "REFUND", refundNo, "REFUND_RESTOCK", now);
    }

    private void writeFlow(Sku after, String changeType, int changeQty, String sourceType,
                           String sourceNo, String reason, Instant now) {
        StockFlow f = new StockFlow();
        f.id = idGenerator.nextId();
        f.skuId = after.id;
        f.changeType = changeType;
        f.changeQty = changeQty;
        f.afterStock = after.stock;
        f.afterLocked = after.locked;
        f.afterSold = after.sold;
        f.beforeStock = after.stock;
        f.beforeLocked = after.locked;
        f.beforeSold = after.sold;
        if ("RESERVE".equals(changeType)) f.beforeLocked = after.locked - changeQty;
        if ("RELEASE".equals(changeType)) f.beforeLocked = after.locked - changeQty;
        if ("SALE".equals(changeType)) {
            f.beforeLocked = after.locked + changeQty;
            f.beforeSold = after.sold - changeQty;
        }
        if ("RESTOCK".equals(changeType)) f.beforeSold = after.sold - changeQty;
        f.sourceType = sourceType;
        f.sourceNo = sourceNo;
        f.reason = reason;
        f.createdAt = now;
        stockFlowRepository.save(f);
    }
}
