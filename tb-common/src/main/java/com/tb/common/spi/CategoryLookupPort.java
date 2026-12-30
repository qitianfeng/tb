package com.tb.common.spi;

/** 类目只读查询端口：供店铺/交易等模块校验类目，避免反向依赖 catalog。 */
public interface CategoryLookupPort {
    boolean exists(long categoryId);
    boolean existsAndEnabled(long categoryId);
}
