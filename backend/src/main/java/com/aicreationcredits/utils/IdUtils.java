package com.aicreationcredits.utils;

public final class IdUtils {

    private IdUtils() {
    }

    public static boolean isValidRequestId(String value) {
        return value != null && value.matches("[\\x00-\\x7F]{1,64}");
    }

    public static Long parsePositiveId(String value) {
        if (value == null || !value.matches("[0-9]+")) {
            return null;
        }

        try {
            long id = Long.parseLong(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}