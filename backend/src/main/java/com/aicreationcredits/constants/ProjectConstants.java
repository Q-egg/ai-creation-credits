package com.aicreationcredits.constants;

import java.util.regex.Pattern;

public final class ProjectConstants {

    private ProjectConstants() {
    }

    public static final int NAME_MAX_LENGTH = 15;
    public static final String DEFAULT_PROJECT_NAME = "默认项目";
    public static final String NO_NAME_PROJECT_NAME = "未命名项目";
    public static final Pattern AUTO_NAME_PATTERN = Pattern.compile(NO_NAME_PROJECT_NAME + "([0-9]+)");
}
