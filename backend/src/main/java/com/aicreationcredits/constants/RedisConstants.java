package com.aicreationcredits.constants;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final String LOGIN_CODE_LIMIT_KEY = "login:code-limit:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_USER_KEY = "login:token:";
    public static final Long LOGIN_USER_TTL = 36000L;

    public static final String USER_SIGN_KEY = "sign:";

    public static final String CREDIT_ACTIVITY_CACHE_KEY = "cache:credits:activity:list";
    public static final long CREDIT_ACTIVITY_REDIS_TTL_SECONDS = 60L;
    public static final long CREDIT_ACTIVITY_TTL_JITTER_SECONDS = 10L;
    public static final long CREDIT_ACTIVITY_STALE_GRACE_SECONDS = 60L;

    public static final String IMAGE_TASK_ID_PREFIX = "image:task";

    public static final String CREDIT_CLAIM_ID_PREFIX = "credit_claim";
    public static final String CREDIT_CLAIM_KEY_PREFIX = "credits:claim:";
    public static final String CREDIT_SECKILL_KEY_PREFIX = "credits:seckill:";
    public static final String CREDIT_CLAIM_CACHE_MISS = "CACHE_MISS";
    public static final String CREDIT_STOCK_KEY_PREFIX = "credits:stock:";
    public static final String CREDIT_CLAIM_PENDING_KEY = "credits:claim:pending";

    public static final String CREDIT_CLAIM_RESERVE_SCRIPT = "claim_credits.lua";
    public static final String CREDIT_CLAIM_FINISH_SCRIPT = "finish_credit_claim.lua";
    public static final String CLAIM_PENDING_ORDERS_SCRIPT = "claim_pending_orders.lua";

    public static final String CREDIT_CLAIM_ACCEPTED = "ACCEPTED";
    public static final String CREDIT_CLAIM_REPEATED = "REPEATED";
    public static final String CREDIT_CLAIM_DISABLED = "DISABLED";
    public static final String CREDIT_CLAIM_NO_CONFIG = "NO_CONFIG";
    public static final String CREDIT_CLAIM_NOT_STARTED = "NOT_STARTED";
    public static final String CREDIT_CLAIM_ENDED = "ENDED";
    public static final String CREDIT_CLAIM_SOLD_OUT = "SOLD_OUT";

    public static final long CREDIT_CLAIM_RETRY_INTERVAL_MILLIS = 5_000;
    public static final long CREDIT_CLAIM_RETRY_AFTER_MILLIS = 30_000;
    public static final int CREDIT_CLAIM_RETRY_BATCH_SIZE = 50;

}
