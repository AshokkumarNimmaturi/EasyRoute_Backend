package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.payment.PaymentEventPayload;
import com.logistics.platform.entity.PaymentStatus;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.PaymentEventConsumerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentEventConsumerServiceImpl implements PaymentEventConsumerService {

    private final ShipmentRepository shipmentRepository;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    @KafkaListener(
            topics = "${app.kafka.topics.payment-events:payment-events}",
            groupId = "${spring.kafka.consumer.group-id:core-service-group}"
    )
    public void consumePaymentEvent(String rawMessage) {
        PaymentEventPayload event;
        try {
            event = objectMapper.readValue(rawMessage, PaymentEventPayload.class);
        } catch (Exception e) {
            log.error("[KAFKA] Failed to deserialize payment-events payload: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid payment-events JSON payload", e);
        }

        Optional<Shipment> shipmentOpt = resolveShipment(event);
        if (shipmentOpt.isEmpty()) {
            log.warn("[KAFKA] Ignoring {} because no matching shipment was found (shipmentId={}, orderId={})",
                    event.getEventType(), event.getShipmentId(), event.getOrderId());
            return;
        }

        Shipment shipment = shipmentOpt.get();

        // Idempotency guard: if Feign /verify-payment already marked SUCCESS, do not duplicate work
        if (shipment.getPaymentStatus() == PaymentStatus.SUCCESS) {
            log.debug("[KAFKA] Shipment {} is already marked PAYMENT_SUCCESS; skipping duplicate event {}",
                    shipment.getId(), event.getEventId());
            return;
        }

        if ("SUCCESS".equalsIgnoreCase(event.getStatus())) {
            shipment.setPaymentStatus(PaymentStatus.SUCCESS);
            if (event.getPaymentId() != null) {
                shipment.setPaymentId(event.getPaymentId());
            }
            shipmentRepository.save(shipment);

            auditLogService.logAction(
                    shipment.getCustomer(),
                    "PAYMENT_SUCCESS_KAFKA",
                    "SHIPMENT",
                    shipment.getId(),
                    "Payment reconciled asynchronously from Kafka payment-events (orderId=" + event.getOrderId() + ")",
                    "0.0.0.0"
            );

            notificationService.sendEmail(
                    shipment.getCustomer().getEmail(),
                    "Payment Receipt for Shipment " + shipment.getTrackingNumber(),
                    "Hello " + shipment.getCustomer().getName() + ",\n\n"
                            + "Your payment of INR " + shipment.getEstimatedCost() + " was confirmed successfully.\n"
                            + "Payment ID: " + event.getPaymentId() + "\n"
                            + "Tracking Number: " + shipment.getTrackingNumber() + "\n\n"
                            + "Best regards,\nEasyRoute Billing Team"
            );
            log.info("[KAFKA] Reconciled PAYMENT_SUCCESS for shipmentId={}, orderId={}", shipment.getId(), event.getOrderId());
        } else if ("FAILED".equalsIgnoreCase(event.getStatus())) {
            if (shipment.getPaymentStatus() == PaymentStatus.FAILED) {
                return;
            }
            shipment.setPaymentStatus(PaymentStatus.FAILED);
            shipmentRepository.save(shipment);

            notificationService.sendEmail(
                    shipment.getCustomer().getEmail(),
                    "Payment Failed for Shipment " + shipment.getTrackingNumber(),
                    "Hello " + shipment.getCustomer().getName() + ",\n\n"
                            + "Your payment failed for shipment " + shipment.getTrackingNumber() + ". Please retry payment from your dashboard.\n\n"
                            + "Best regards,\nEasyRoute Billing Team"
            );
            log.info("[KAFKA] Reconciled PAYMENT_FAILED for shipmentId={}, orderId={}", shipment.getId(), event.getOrderId());
        }
    }

    private Optional<Shipment> resolveShipment(PaymentEventPayload event) {
        if (event.getShipmentId() != null && !event.getShipmentId().isBlank()) {
            try {
                Optional<Shipment> byId = shipmentRepository.findById(UUID.fromString(event.getShipmentId()));
                if (byId.isPresent()) {
                    return byId;
                }
            } catch (IllegalArgumentException ignored) {
                // Fall back to orderId lookup if shipmentId is not a valid UUID
            }
        }
        if (event.getOrderId() != null && !event.getOrderId().isBlank()) {
            return shipmentRepository.findByRazorpayOrderId(event.getOrderId());
        }
        return Optional.empty();
    }
}
