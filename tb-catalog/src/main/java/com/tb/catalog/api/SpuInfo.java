package com.tb.catalog.api;

import java.time.Instant;

public record SpuInfo(long spuId, long shopId, long categoryId, String title, String imagesJson,
                      String status, int soldCount, Instant onSaleAt) {}
