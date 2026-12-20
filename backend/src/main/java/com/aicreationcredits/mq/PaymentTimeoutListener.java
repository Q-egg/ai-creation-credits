package com.aicreationcredits.mq;

import com.aicreationcredits.task.PaymentTimeoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.messaging.handler.annotation.Header;

import static com.aicreationcredits.constants.MqConstants.PAYMENT_TIMEOUT_QUEUE;

@Component
@RequiredArgsConstructor
public class PaymentTimeoutListener {
    private final PaymentTimeoutService service;

    private final DeadLetterReplayService replayService;

    @RabbitListener(queues = PAYMENT_TIMEOUT_QUEUE)
    public void receive(PaymentTimeoutMessage message,
            @Header(name = DeadLetterReplayService.REPLAY_HEADER, required = false) String replayId) {
        replayService.deliver(replayId, DeadLetterReplayService.timeoutKey(message), () -> service.onCheck(message));
    }
}
