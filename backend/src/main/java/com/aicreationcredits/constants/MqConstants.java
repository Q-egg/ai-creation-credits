package com.aicreationcredits.constants;

public class MqConstants {

    public static final String ORDER_EXCHANGE = "ai-creation-credits.order.exchange";
    public static final String ORDER_DEAD_EXCHANGE = "ai-creation-credits.order.dlx";
    public static final String ORDER_DEAD_QUEUE = "ai-creation-credits.order.dead";
    public static final String ORDER_FAILED_KEY = "order.failed";

    public static final String CREDIT_CLAIM_QUEUE = "ai-creation-credits.credit.claim";
    public static final String CREDIT_CLAIM_KEY = "credit.claim";
    public static final String IMAGE_TASK_QUEUE = "ai-creation-credits.image.task";

    // 使用新队列声明新的死信交换机，避免修改已有队列的参数。
    public static final String PAYMENT_TIMEOUT_QUEUE = "ai-creation-credits.order.payment-timeout";
}
