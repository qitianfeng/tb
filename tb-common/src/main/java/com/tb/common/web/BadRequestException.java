package com.tb.common.web;

public class BadRequestException extends BizException {
    public BadRequestException() { super(ErrorCode.BAD_REQUEST); }
    public BadRequestException(String message) { super(ErrorCode.BAD_REQUEST, message); }
}
