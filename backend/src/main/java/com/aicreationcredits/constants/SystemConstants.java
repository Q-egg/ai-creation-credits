package com.aicreationcredits.constants;

public class SystemConstants {
    public static final String USER_NICK_NAME_PREFIX = "ai_creation_credits_";

    public static final int DEFAULT_PAGE_NUM = 1;
    public static final int DEFAULT_PAGE_SIZE = 5;

    // 生图历史和积分流水默认每页 10 条。
    public static final int MAX_PAGE_SIZE = 10;

    public static final int PAGE_SIZE_LIMIT = 50;
    public static final String INVALID_PAGE = "页码须大于等于 1，每页条数须为 1–" + PAGE_SIZE_LIMIT;
    public static final String DEFAULT_SORT = "desc";

    // @RequestParam 的 defaultValue 要求字符串常量。
    public static final String DEFAULT_CURRENT_PARAM = "" + DEFAULT_PAGE_NUM;
    public static final String DEFAULT_HISTORY_SIZE_PARAM = "" + MAX_PAGE_SIZE;
}
