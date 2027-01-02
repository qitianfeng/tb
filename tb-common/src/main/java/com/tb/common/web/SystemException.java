package com.tb.common.web;

public class SystemException extends BizException {
    public SystemException() { super(ErrorCode.SYSTEM_ERROR); }
    public SystemException(String message) { super(ErrorCode.SYSTEM_ERROR, message); }
}
