package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.ShipmentEventPayload;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.ShipmentAuditConsumerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentAuditConsumerServiceImpl implements ShipmentAuditConsumerService {

    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    @Override
    @KafkaListener(
            topics = "${app.kafka.topics.shipment-events:shipment-events}",
            groupId = "shipment-audit-group"
    )
    public void consumeShipmentEventForAudit(String rawMessage) {
        ShipmentEventPayload event;
        try {
            event = objectMapper.readValue(rawMessage, ShipmentEventPayload.class);
        } catch (Exception e) {
            log.error("[KAFKA AUDIT] Failed to deserialize shipment-events payload: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid shipment-events JSON payload", e);
        }

        if (event.getEventType() == null || event.getShipmentId() == null) {
            return;
        }

        String ip = event.getIpAddress() != null ? event.getIpAddress() : "0.0.0.0";

        switch (event.getEventType()) {
            case "SHIPMENT_BOOKED" -> auditLogService.logAction(
                    event.getCustomerId(),
                    "SHIPMENT_CREATED",
                    "SHIPMENT",
                    event.getShipmentId(),
                    "Shipment booked with tracking " + event.getTrackingNumber(),
                    ip
            );
            case "TRUCK_ASSIGNED" -> {
                String action = event.isBulkAssignment() ? "BULK_ASSIGN_TRUCK" : "ASSIGN_TRUCK";
                String prefix = event.isBulkAssignment() ? "Bulk assigned to truck: " : "Assigned truck: ";
                auditLogService.logAction(
                        event.getActorUserId(),
                        action,
                        "SHIPMENT",
                        event.getShipmentId(),
                        prefix + event.getTruckRegistrationNumber(),
                        ip
                );
            }
            case "PICKUP_PARTNER_ASSIGNED" -> auditLogService.logAction(
                    event.getActorUserId(),
                    "ASSIGN_PICKUP_PARTNER",
                    "SHIPMENT",
                    event.getShipmentId(),
                    "Assigned pickup partner: " + event.getPickupPartnerName(),
                    ip
            );
            case "SHIPMENT_STATUS_CHANGED" -> {
                if (event.isAdminCancelled()) {
                    auditLogService.logAction(
                            event.getActorUserId(),
                            "CANCEL_SHIPMENT",
                            "SHIPMENT",
                            event.getShipmentId(),
                            event.getCancellationReason(),
                            ip
                    );
                } else {
                    auditLogService.logAction(
                            event.getActorUserId(),
                            "SHIPMENT_STATUS_CHANGED",
                            "SHIPMENT",
                            event.getShipmentId(),
                            event.getOldStatus() + " -> " + event.getNewStatus(),
                            ip
                    );
                }
            }
            default -> log.debug("[KAFKA AUDIT] Unhandled shipment eventType={}", event.getEventType());
        }
    }
}
