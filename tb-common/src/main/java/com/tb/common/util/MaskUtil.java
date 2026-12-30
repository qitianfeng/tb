package com.tb.common.util;

public final class MaskUtil {
    private MaskUtil() {}

    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return "****";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
