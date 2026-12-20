package com.aicreationcredits.mq;

import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.infra.TrafficGate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** 仅供已有持久化补投记录的领取和生图任务使用。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskPublisher {
    private final RabbitTemplate rabbit;
    private final TrafficProtection traffic;

    public void send(String exchange, String routingKey, Object message) {
        TrafficGate.Permit permit = traffic.getBroker().tryEnter();
        if (permit == null) return;
        boolean failed = false;
        try {
            rabbit.convertAndSend(exchange, routingKey, message);
        } catch (AmqpException e) {
            failed = true;
            log.warn("消息发送失败，保留待投递记录，routingKey={}", routingKey, e);
        } finally {
            permit.finish(failed);
        }
    }
}
