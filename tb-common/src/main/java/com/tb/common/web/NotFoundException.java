package com.tb.common.web;

public class NotFoundException extends BizException {
    public NotFoundException() { super(ErrorCode.NOT_FOUND); }
    public NotFoundException(String message) { super(ErrorCode.NOT_FOUND, message); }
}
