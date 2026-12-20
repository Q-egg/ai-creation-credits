package com.aicreationcredits.constants;

public final class CreditConstants {

    public static final int NORMAL_ACTIVITY = 0;
    public static final int SECKILL_ACTIVITY = 1;
    public static final int ACTIVITY_ENABLED = 1;
    public static final int CLAIM_PENDING = 0;
    public static final int CLAIM_GRANTED = 1;
    public static final int CLAIM_FAILED = 2;
    public static final int LEDGER_GRANT = 1;
    public static final int LEDGER_FREEZE = 2;
    public static final int LEDGER_DEDUCT = 3;
    public static final int LEDGER_RELEASE = 4;
    public static final int LEDGER_RECHARGE = 5;
    public static final int LEDGER_REFUND = 6;
    public static final int LEDGER_SIGN = 7;
    public static final int LEDGER_REGISTRATION = 8;
    public static final int LEDGER_FIRST_IMAGE = 9;
    public static final int LEDGER_ADMIN = 10;
    public static final int SIGN_POINTS = 5;
    public static final int REGISTRATION_POINTS = 100;
    public static final int FIRST_IMAGE_POINTS = 20;

    public static final long CREDIT_ACTIVITY_LOCAL_TTL_SECONDS = 5L;

    public static final int ACTIVITY_TITLE_MAX_LENGTH = 80;
    public static final int MYSQL_DATETIME_MIN_YEAR = 1000;
    public static final int MYSQL_DATETIME_MAX_YEAR = 9999;

    private CreditConstants() {
    }
}
