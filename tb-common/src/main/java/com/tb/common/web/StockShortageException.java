package com.tb.common.web;

public class StockShortageException extends BizException {
    public StockShortageException() { super(ErrorCode.STOCK_SHORTAGE); }
    public StockShortageException(String message) { super(ErrorCode.STOCK_SHORTAGE, message); }
}
