package com.logistics.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.payment.PaymentEventPayload;
import com.logistics.platform.entity.PaymentStatus;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.User;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.serviceImpl.PaymentEventConsumerServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentKafkaConsumerTests {

    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private NotificationService notificationService;

    private ObjectMapper objectMapper;
    private PaymentEventConsumerServiceImpl consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        consumer = new PaymentEventConsumerServiceImpl(
                shipmentRepository, auditLogService, notificationService, objectMapper
        );
    }

    @Test
    void reconcilesPendingShipmentViaOrderIdFallbackWhenWebhookArrives() throws Exception {
        UUID shipmentId = UUID.randomUUID();
        User customer = User.builder().name("Cust").email("cust@example.com").role(Role.ROLE_CUSTOMER).build();
        Shipment shipment = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-KFK1")
                .razorpayOrderId("order_kfk_1")
                .estimatedCost(BigDecimal.valueOf(450))
                .paymentStatus(PaymentStatus.PENDING)
                .build();
        shipment.setId(shipmentId);

        when(shipmentRepository.findByRazorpayOrderId("order_kfk_1")).thenReturn(Optional.of(shipment));
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentEventPayload event = PaymentEventPayload.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType("PAYMENT_SUCCEEDED")
                .shipmentId(null)
                .orderId("order_kfk_1")
                .paymentId("pay_kfk_1")
                .status("SUCCESS")
                .occurredAt(Instant.now())
                .build();

        consumer.consumePaymentEvent(objectMapper.writeValueAsString(event));

        assertEquals(PaymentStatus.SUCCESS, shipment.getPaymentStatus());
        assertEquals("pay_kfk_1", shipment.getPaymentId());
        verify(auditLogService).logAction(eq(customer), eq("PAYMENT_SUCCESS_KAFKA"), eq("SHIPMENT"), eq(shipmentId), any(), any());
        verify(notificationService).sendEmail(eq("cust@example.com"), contains("Payment Receipt"), contains("pay_kfk_1"));
    }

    @Test
    void skipsDuplicateEventWhenShipmentIsAlreadyPaid() throws Exception {
        UUID shipmentId = UUID.randomUUID();
        User customer = User.builder().name("Cust").email("cust@example.com").role(Role.ROLE_CUSTOMER).build();
        Shipment shipment = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-KFK2")
                .paymentStatus(PaymentStatus.SUCCESS)
                .build();
        shipment.setId(shipmentId);

        when(shipmentRepository.findById(shipmentId)).thenReturn(Optional.of(shipment));

        PaymentEventPayload event = PaymentEventPayload.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType("PAYMENT_SUCCEEDED")
                .shipmentId(shipmentId.toString())
                .orderId("order_kfk_2")
                .paymentId("pay_kfk_2")
                .status("SUCCESS")
                .occurredAt(Instant.now())
                .build();

        consumer.consumePaymentEvent(objectMapper.writeValueAsString(event));

        verify(shipmentRepository, never()).save(any());
        verify(notificationService, never()).sendEmail(any(), any(), any());
    }
}
