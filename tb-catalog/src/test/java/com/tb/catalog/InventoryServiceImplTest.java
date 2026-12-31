package com.tb.catalog;

import com.tb.catalog.domain.Sku;
import com.tb.catalog.domain.StockFlow;
import com.tb.catalog.inventory.InventoryServiceImpl;
import com.tb.catalog.repository.SkuRepository;
import com.tb.catalog.repository.SpuRepository;
import com.tb.catalog.repository.StockFlowRepository;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.StockShortageException;
import com.tb.common.web.SystemException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private SkuRepository skuRepository;
    private SpuRepository spuRepository;
    private StockFlowRepository stockFlowRepository;
    private InventoryServiceImpl service;

    @BeforeEach
    void setUp() {
        skuRepository = mock(SkuRepository.class);
        spuRepository = mock(SpuRepository.class);
        stockFlowRepository = mock(StockFlowRepository.class);
        service = new InventoryServiceImpl(skuRepository, spuRepository, stockFlowRepository,
                new SnowflakeIdGenerator(1), () -> NOW);
    }

    private static Sku sku(long id, int stock, int locked, int sold) {
        Sku s = new Sku();
        s.id = id;
        s.spuId = 100L;
        s.price = 1999L;
        s.stock = stock;
        s.locked = locked;
        s.sold = sold;
        return s;
    }

    @Test
    void reserveIncrementsLockedAndWritesFlow() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("O1", 1L, "RESERVE")).thenReturn(false);
        when(skuRepository.reserve(eq(1L), eq(3), any())).thenReturn(1);
        when(skuRepository.findById(1L)).thenReturn(Optional.of(sku(1L, 10, 3, 0)));

        service.reserve("O1", 1L, 3);

        ArgumentCaptor<StockFlow> captor = ArgumentCaptor.forClass(StockFlow.class);
        verify(stockFlowRepository).save(captor.capture());
        StockFlow f = captor.getValue();
        assertEquals("RESERVE", f.changeType);
        assertEquals(3, f.changeQty);
        assertEquals(0, f.beforeLocked);
        assertEquals(3, f.afterLocked);
        assertEquals("ORDER", f.sourceType);
        assertEquals("O1", f.sourceNo);
        assertEquals(NOW, f.createdAt);
    }

    @Test
    void reserveIsIdempotentBySourceNo() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("O1", 1L, "RESERVE")).thenReturn(true);
        service.reserve("O1", 1L, 3);
        verify(skuRepository, never()).reserve(anyLong(), anyInt(), any());
        verify(stockFlowRepository, never()).save(any());
    }

    @Test
    void reserveFailsWithStockShortageWhenCasAffectsZeroRows() {
        when(skuRepository.reserve(eq(1L), eq(100), any())).thenReturn(0);
        assertThrows(StockShortageException.class, () -> service.reserve("O1", 1L, 100));
        verify(stockFlowRepository, never()).save(any());
    }

    @Test
    void reserveFailsWhenSkuMissingAfterCas() {
        when(skuRepository.reserve(eq(1L), eq(1), any())).thenReturn(1);
        when(skuRepository.findById(1L)).thenReturn(Optional.empty());
        assertThrows(SystemException.class, () -> service.reserve("O1", 1L, 1));
    }

    @Test
    void confirmSaleMovesLockedToSoldAndIncrementsSpuSoldCount() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("P1", 1L, "SALE")).thenReturn(false);
        when(skuRepository.confirmSale(eq(1L), eq(2), any())).thenReturn(1);
        when(skuRepository.findById(1L)).thenReturn(Optional.of(sku(1L, 10, 0, 2)));

        service.confirmSale("P1", 1L, 2);

        ArgumentCaptor<StockFlow> captor = ArgumentCaptor.forClass(StockFlow.class);
        verify(stockFlowRepository).save(captor.capture());
        StockFlow f = captor.getValue();
        assertEquals("SALE", f.changeType);
        assertEquals(2, f.beforeLocked);
        assertEquals(0, f.afterLocked);
        assertEquals(0, f.beforeSold);
        assertEquals(2, f.afterSold);
        verify(spuRepository).incrementSoldCount(eq(100L), eq(2), any());
    }

    @Test
    void confirmSaleIsIdempotentAndGuardsFailure() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("P1", 1L, "SALE")).thenReturn(true);
        service.confirmSale("P1", 1L, 2);
        verify(skuRepository, never()).confirmSale(anyLong(), anyInt(), any());
        verify(spuRepository, never()).incrementSoldCount(anyLong(), anyInt(), any());

        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("P2", 1L, "SALE")).thenReturn(false);
        when(skuRepository.confirmSale(eq(1L), eq(2), any())).thenReturn(0);
        assertThrows(SystemException.class, () -> service.confirmSale("P2", 1L, 2));
    }

    @Test
    void releaseDecrementsLockedAndIsIdempotent() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("O1", 1L, "RELEASE")).thenReturn(false);
        when(skuRepository.release(eq(1L), eq(3), any())).thenReturn(1);
        when(skuRepository.findById(1L)).thenReturn(Optional.of(sku(1L, 10, 2, 0)));

        service.release("O1", 1L, 3);

        ArgumentCaptor<StockFlow> captor = ArgumentCaptor.forClass(StockFlow.class);
        verify(stockFlowRepository).save(captor.capture());
        StockFlow f = captor.getValue();
        assertEquals("RELEASE", f.changeType);
        assertEquals(-3, f.changeQty);
        assertEquals(5, f.beforeLocked);
        assertEquals(2, f.afterLocked);

        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("O1", 1L, "RELEASE")).thenReturn(true);
        service.release("O1", 1L, 3);
        verify(skuRepository, org.mockito.Mockito.times(1)).release(anyLong(), anyInt(), any());
    }

    @Test
    void releaseFailureRaisesSystemError() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("O1", 1L, "RELEASE")).thenReturn(false);
        when(skuRepository.release(eq(1L), eq(3), any())).thenReturn(0);
        assertThrows(SystemException.class, () -> service.release("O1", 1L, 3));
    }

    @Test
    void restockDecrementsSoldAndSkipsWhenNotRequired() {
        service.restock("R1", 1L, 2, false);
        verify(stockFlowRepository, never()).existsBySourceNoAndSkuIdAndChangeType(anyString(), anyLong(), anyString());
        verify(skuRepository, never()).restock(anyLong(), anyInt(), any());

        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("R1", 1L, "RESTOCK")).thenReturn(false);
        when(skuRepository.restock(eq(1L), eq(2), any())).thenReturn(1);
        when(skuRepository.findById(1L)).thenReturn(Optional.of(sku(1L, 10, 0, 3)));

        service.restock("R1", 1L, 2, true);

        ArgumentCaptor<StockFlow> captor = ArgumentCaptor.forClass(StockFlow.class);
        verify(stockFlowRepository).save(captor.capture());
        StockFlow f = captor.getValue();
        assertEquals("RESTOCK", f.changeType);
        assertEquals(-2, f.changeQty);
        assertEquals(5, f.beforeSold);
        assertEquals(3, f.afterSold);
        assertEquals("REFUND", f.sourceType);
    }

    @Test
    void restockIsIdempotentAndGuardsFailure() {
        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("R1", 1L, "RESTOCK")).thenReturn(true);
        service.restock("R1", 1L, 2, true);
        verify(skuRepository, never()).restock(anyLong(), anyInt(), any());

        when(stockFlowRepository.existsBySourceNoAndSkuIdAndChangeType("R2", 1L, "RESTOCK")).thenReturn(false);
        when(skuRepository.restock(eq(1L), eq(2), any())).thenReturn(0);
        assertThrows(SystemException.class, () -> service.restock("R2", 1L, 2, true));
    }
}
