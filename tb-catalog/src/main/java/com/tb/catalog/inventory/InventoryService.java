package com.tb.catalog.inventory;

public interface InventoryService {
    void reserve(String orderNo, long skuId, int quantity);
    void confirmSale(String paymentNo, long skuId, int quantity);
    void release(String orderNo, long skuId, int quantity);
    void restock(String refundNo, long skuId, int quantity, boolean restockRequired);
}
