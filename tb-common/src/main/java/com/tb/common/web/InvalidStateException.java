package com.tb.common.web;

public class InvalidStateException extends BizException {
    public InvalidStateException() { super(ErrorCode.INVALID_STATE); }
    public InvalidStateException(String message) { super(ErrorCode.INVALID_STATE, message); }
}
