package com.tb.common.web;

public class UnauthorizedException extends BizException {
    public UnauthorizedException() { super(ErrorCode.UNAUTHORIZED); }
    public UnauthorizedException(String message) { super(ErrorCode.UNAUTHORIZED, message); }
}
