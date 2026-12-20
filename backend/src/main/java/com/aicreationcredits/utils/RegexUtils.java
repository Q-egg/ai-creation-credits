package com.aicreationcredits.utils;

import cn.hutool.core.util.StrUtil;

/**
 * @author G-egg
 */
public class RegexUtils {
    public static boolean isPhoneInvalid(String phone) {
        return StrUtil.isBlank(phone) || !phone.matches(RegexPatterns.PHONE_REGEX);
    }
}
