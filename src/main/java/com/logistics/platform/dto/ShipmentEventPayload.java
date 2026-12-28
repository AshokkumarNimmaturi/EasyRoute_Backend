package com.logistics.platform.dto;

import com.logistics.platform.entity.ShipmentStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentEventPayload {
    private String eventId;
    private String eventType; // SHIPMENT_BOOKED, TRUCK_ASSIGNED, PICKUP_PARTNER_ASSIGNED, SHIPMENT_STATUS_CHANGED
    private boolean bulkAssignment;

    private UUID shipmentId;
    private String trackingNumber;

    private UUID customerId;
    private String customerEmail;
    private String customerName;
    private String customerPhone;

    private UUID driverId;
    private String driverEmail;
    private String driverName;
    private String driverPhone;

    private UUID pickupPartnerId;
    private String pickupPartnerEmail;
    private String pickupPartnerName;

    private String truckRegistrationNumber;
    private String pickupAddress;
    private String pickupCity;
    private String dropAddress;
    private String dropCity;

    private BigDecimal totalWeightKg;
    private BigDecimal estimatedCost;
    private String paymentMode;

    private ShipmentStatus oldStatus;
    private ShipmentStatus newStatus;
    private LocalDateTime actualPickupTime;
    private LocalDateTime actualDeliveryTime;
    private String cancellationReason;

    private UUID actorUserId;
    private boolean adminCancelled;
    private String ipAddress;
    private Instant occurredAt;
}
