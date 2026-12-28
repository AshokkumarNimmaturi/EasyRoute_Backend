package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.ShipmentEventPayload;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.ShipmentNotificationConsumerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentNotificationConsumerServiceImpl implements ShipmentNotificationConsumerService {

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @Override
    @KafkaListener(
            topics = "${app.kafka.topics.shipment-events:shipment-events}",
            groupId = "shipment-notification-group"
    )
    public void consumeShipmentEventForNotification(String rawMessage) {
        ShipmentEventPayload event;
        try {
            event = objectMapper.readValue(rawMessage, ShipmentEventPayload.class);
        } catch (Exception e) {
            log.error("[KAFKA NOTIFY] Failed to deserialize shipment-events payload: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid shipment-events JSON payload", e);
        }

        if (event.getEventType() == null) {
            return;
        }

        switch (event.getEventType()) {
            case "SHIPMENT_BOOKED" -> sendBookingConfirmation(event);
            case "TRUCK_ASSIGNED" -> sendAssignmentNotifications(event);
            case "PICKUP_PARTNER_ASSIGNED" -> sendPickupPartnerNotification(event);
            case "SHIPMENT_STATUS_CHANGED" -> sendStatusChangeNotifications(event);
            default -> log.debug("[KAFKA NOTIFY] Unhandled shipment eventType={}", event.getEventType());
        }
    }

    private void sendBookingConfirmation(ShipmentEventPayload event) {
        String body = "Hello " + event.getCustomerName() + ",\n\n"
                + "Your shipment has been booked successfully!\n\n"
                + "Tracking Number: " + event.getTrackingNumber() + "\n"
                + "Route: " + event.getPickupCity() + " -> " + event.getDropCity() + "\n"
                + "Total Weight: " + event.getTotalWeightKg() + " kg\n"
                + "Estimated Cost: INR " + event.getEstimatedCost() + "\n"
                + "Payment Mode: " + event.getPaymentMode() + "\n\n"
                + "We will notify you once a carrier truck is assigned.\n\n"
                + "Best regards,\nEasyRoute Operations Team";

        notificationService.sendEmail(
                event.getCustomerEmail(),
                "Booking Confirmed: " + event.getTrackingNumber(),
                body
        );
    }

    private void sendAssignmentNotifications(ShipmentEventPayload event) {
        String customerBody = "Hello " + event.getCustomerName() + ",\n\n"
                + "Great news! Your shipment (Tracking: " + event.getTrackingNumber() + ") has been assigned to a transporter.\n"
                + "Truck Registration: " + event.getTruckRegistrationNumber() + "\n"
                + "Driver Name: " + event.getDriverName() + "\n"
                + "Driver Phone: " + event.getDriverPhone() + "\n\n"
                + "Thank you for using EasyRoute!";
        notificationService.sendEmail(
                event.getCustomerEmail(),
                "Your EasyRoute Shipment has been Assigned!",
                customerBody
        );

        if (event.getDriverEmail() != null) {
            String driverBody = "Hello " + event.getDriverName() + ",\n\n"
                    + "You have been assigned a new shipment!\n\n"
                    + "Tracking Number: " + event.getTrackingNumber() + "\n"
                    + "Truck: " + event.getTruckRegistrationNumber() + "\n"
                    + "Pickup: " + event.getPickupAddress() + ", " + event.getPickupCity() + "\n"
                    + "Drop: " + event.getDropAddress() + ", " + event.getDropCity() + "\n"
                    + "Total Weight: " + event.getTotalWeightKg() + " kg\n\n"
                    + "Please log into your EasyRoute driver dashboard to begin pickup.\n\n"
                    + "Best regards,\nEasyRoute Dispatch Team";
            notificationService.sendEmail(
                    event.getDriverEmail(),
                    "New Load Assigned: " + event.getTrackingNumber(),
                    driverBody
            );
        }

        if (event.getPickupPartnerEmail() != null) {
            sendPickupPartnerNotification(event);
        }
    }

    private void sendPickupPartnerNotification(ShipmentEventPayload event) {
        if (event.getPickupPartnerEmail() == null) {
            return;
        }
        String partnerBody = "Hello " + event.getPickupPartnerName() + ",\n\n"
                + "You have been assigned a pickup task!\n\n"
                + "Tracking Number: " + event.getTrackingNumber() + "\n"
                + "Pickup Address: " + event.getPickupAddress() + ", " + event.getPickupCity() + "\n"
                + "Customer: " + event.getCustomerName() + " (" + event.getCustomerPhone() + ")\n"
                + "Weight: " + event.getTotalWeightKg() + " kg\n\n"
                + "Best regards,\nEasyRoute Operations Team";
        notificationService.sendEmail(
                event.getPickupPartnerEmail(),
                "New Pickup Task Assigned: " + event.getTrackingNumber(),
                partnerBody
        );
    }

    private void sendStatusChangeNotifications(ShipmentEventPayload event) {
        ShipmentStatus newStatus = event.getNewStatus();
        if (newStatus == null) {
            return;
        }

        String statusLabel = newStatus.name().replace("_", " ");
        String subject = "Shipment Update: " + event.getTrackingNumber() + " is now " + statusLabel;

        StringBuilder body = new StringBuilder();
        body.append("Hello ").append(event.getCustomerName()).append(",\n\n");
        body.append("Your shipment status has been updated to: ").append(statusLabel).append(".\n\n");
        body.append("Tracking Number: ").append(event.getTrackingNumber()).append("\n");
        body.append("Route: ").append(event.getPickupCity()).append(" -> ").append(event.getDropCity()).append("\n");

        if (newStatus == ShipmentStatus.PICKED) {
            body.append("Pickup Time: ")
                    .append(event.getActualPickupTime() != null ? event.getActualPickupTime().toString() : "Just now")
                    .append("\n");
            body.append("Your cargo has been collected from the origin and is being prepared for transit.\n");
        } else if (newStatus == ShipmentStatus.IN_TRANSIT) {
            body.append("Your package is on the way to ").append(event.getDropCity()).append(".\n");
            if (event.getTruckRegistrationNumber() != null) {
                body.append("Carrier Truck: ").append(event.getTruckRegistrationNumber()).append("\n");
            }
        } else if (newStatus == ShipmentStatus.DELIVERED) {
            body.append("Delivery Completed: ")
                    .append(event.getActualDeliveryTime() != null ? event.getActualDeliveryTime().toString() : "Just now")
                    .append("\n");
            body.append("Your shipment has reached the destination safely. Thank you for choosing EasyRoute!\n");
        } else if (newStatus == ShipmentStatus.CANCELLED) {
            body.append("Reason for Cancellation: ")
                    .append(event.getCancellationReason() != null ? event.getCancellationReason() : "Not specified")
                    .append("\n");
        }

        body.append("\nYou can track your shipment anytime by logging into your EasyRoute dashboard.\n\n");
        body.append("Best regards,\nEasyRoute Operations Team");

        notificationService.sendEmail(event.getCustomerEmail(), subject, body.toString());

        if (newStatus == ShipmentStatus.CANCELLED) {
            String cancelBody = "Shipment " + event.getTrackingNumber() + " (" + event.getPickupCity()
                    + " -> " + event.getDropCity() + ") has been CANCELLED.\n"
                    + "Reason: " + (event.getCancellationReason() != null ? event.getCancellationReason() : "Not specified");
            if (event.getDriverEmail() != null) {
                notificationService.sendEmail(
                        event.getDriverEmail(),
                        "Shipment Cancelled: " + event.getTrackingNumber(),
                        "Hello " + event.getDriverName() + ",\n\n" + cancelBody
                );
            }
            if (event.getPickupPartnerEmail() != null) {
                notificationService.sendEmail(
                        event.getPickupPartnerEmail(),
                        "Pickup Cancelled: " + event.getTrackingNumber(),
                        "Hello " + event.getPickupPartnerName() + ",\n\n" + cancelBody
                );
            }
        }
    }
}
