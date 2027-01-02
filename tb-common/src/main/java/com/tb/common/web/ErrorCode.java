package com.tb.common.web;

public enum ErrorCode {
    SUCCESS(0, 200, "success"),
    BAD_REQUEST(40001, 400, "参数错误"),
    UNAUTHORIZED(40100, 401, "未登录或登录已失效"),
    FORBIDDEN(40300, 403, "无权限访问"),
    NOT_FOUND(40400, 404, "资源不存在"),
    STOCK_SHORTAGE(40901, 409, "库存不足"),
    INVALID_STATE(40902, 409, "当前状态不允许该操作"),
    SYSTEM_ERROR(50000, 500, "系统繁忙，请稍后重试");

    private final int code;
    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int code, int httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int code() { return code; }
    public int httpStatus() { return httpStatus; }
    public String defaultMessage() { return defaultMessage; }

    public static ErrorCode of(int code) {
        for (ErrorCode e : values()) {
            if (e.code == code) return e;
        }
        return null;
    }
}
