package com.aicreationcredits.constants;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ImageTaskConstants {

    public static final ZoneId IMAGE_ZONE = ZoneId.of("Asia/Shanghai");
    public static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);

    public static final int TASK_QUEUED = 0;
    public static final int TASK_RUNNING = 1;
    public static final int TASK_SUCCEEDED = 2;
    public static final int TASK_FAILED = 3;
    public static final int TASK_TIMED_OUT = 4;
    public static final int TASK_SETTLING = 5;
    public static final int TASK_PARTIAL = 6;
    public static final int TASK_CANCELLED = 7;

    public static final Map<String, String> SIZES = Map.of(
            "1:1", "1024*1024", "4:3", "1152*864", "3:4", "864*1152", "16:9", "1280*720",
            "9:16", "720*1280", "3:2", "1248*832", "2:3", "832*1248", "21:9", "1456*624");

    public static final Set<String> CATEGORIES = Set.of("风景自然", "花卉植物", "人像写真", "建筑空间",
            "城市人文", "光影氛围", "艺术创意");

    public static final int PROMPT_MAX_LENGTH = 500;

    private ImageTaskConstants() {
    }
}
