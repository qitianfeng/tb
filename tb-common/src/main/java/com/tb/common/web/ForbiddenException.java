package com.tb.common.web;

public class ForbiddenException extends BizException {
    public ForbiddenException() { super(ErrorCode.FORBIDDEN); }
    public ForbiddenException(String message) { super(ErrorCode.FORBIDDEN, message); }
}
