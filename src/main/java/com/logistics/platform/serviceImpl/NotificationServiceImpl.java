package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.config.RabbitMQConfig;
import com.logistics.platform.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public void sendEmail(String to, String subject, String body) {
        if (to == null || to.isBlank()) {
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("to", to);
        payload.put("subject", subject);
        payload.put("body", body);
        payload.put("type", "EMAIL");
        publishAfterCommitIfTransactional(payload, to);
    }

    @Override
    public void sendTemplateEmail(String to, String subject, String template, Map<String, Object> model) {
        if (to == null || to.isBlank()) {
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("to", to);
        payload.put("subject", subject);
        payload.put("template", template);
        payload.put("model", model);
        payload.put("type", "EMAIL");
        publishAfterCommitIfTransactional(payload, to);
    }

    private void publishAfterCommitIfTransactional(Map<String, Object> payload, String recipient) {
        final String message;
        try {
            message = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.error("Failed to serialize notification payload for {}: {}", recipient, e.getMessage());
            return;
        }

        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(message, recipient);
                }
            });
        } else {
            dispatch(message, recipient);
        }
    }

    private void dispatch(String message, String recipient) {
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.NOTIFICATION_EXCHANGE,
                    RabbitMQConfig.NOTIFICATION_ROUTING_KEY,
                    message
            );
            log.debug("Published notification to RabbitMQ for {}", recipient);
        } catch (Exception e) {
            log.error("Failed to publish notification to RabbitMQ for {}: {}", recipient, e.getMessage());
        }
    }
}
