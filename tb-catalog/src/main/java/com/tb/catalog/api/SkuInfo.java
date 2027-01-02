package com.tb.catalog.api;

public record SkuInfo(long skuId, long spuId, long price, int stock, int locked, int sold) {
    public int availableStock() { return stock - locked - sold; }
}
