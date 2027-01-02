package com.tb.common.web;

public final class PageValidator {
    private PageValidator() {}

    public static void validate(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new BadRequestException("分页参数非法");
        }
    }
}
