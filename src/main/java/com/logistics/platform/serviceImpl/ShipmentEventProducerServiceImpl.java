package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.ShipmentEventPayload;
import com.logistics.platform.service.ShipmentEventProducerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentEventProducerServiceImpl implements ShipmentEventProducerService {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.shipment-events:shipment-events}")
    private String shipmentEventsTopic;

    @Override
    public void publish(ShipmentEventPayload event) {
        final String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            log.error("[KAFKA] Failed to serialize ShipmentEventPayload for shipmentId={}: {}",
                    event.getShipmentId(), e.getMessage());
            return;
        }

        String partitionKey = event.getShipmentId() != null
                ? event.getShipmentId().toString()
                : event.getTrackingNumber();

        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendToKafka(partitionKey, payload, event);
                }
            });
        } else {
            sendToKafka(partitionKey, payload, event);
        }
    }

    private void sendToKafka(String key, String payload, ShipmentEventPayload event) {
        kafkaTemplate.send(shipmentEventsTopic, key, payload)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("[KAFKA] Failed to publish {} for shipmentId={}: {}",
                                event.getEventType(), event.getShipmentId(), ex.getMessage());
                    } else {
                        log.info("[KAFKA] Published {} to topic={} partition={} offset={} key={}",
                                event.getEventType(),
                                shipmentEventsTopic,
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset(),
                                key);
                    }
                });
    }
}
