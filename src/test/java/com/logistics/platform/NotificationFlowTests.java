package com.logistics.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.client.PaymentOrderResult;
import com.logistics.platform.client.PaymentServiceClient;
import com.logistics.platform.config.RabbitMQConfig;
import com.logistics.platform.dto.ShipmentEventPayload;
import com.logistics.platform.dto.ShipmentItemDTO;
import com.logistics.platform.dto.request.AssignmentRequest;
import com.logistics.platform.dto.request.BulkAssignmentRequest;
import com.logistics.platform.dto.request.PaymentVerifyRequest;
import com.logistics.platform.dto.request.ShipmentCreateRequest;
import com.logistics.platform.dto.request.ShipmentStatusUpdateRequest;
import com.logistics.platform.dto.request.SupportTicketReplyRequest;
import com.logistics.platform.entity.PaymentStatus;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.entity.SupportTicket;
import com.logistics.platform.entity.SupportTicketStatus;
import com.logistics.platform.entity.Truck;
import com.logistics.platform.entity.User;
import com.logistics.platform.exception.BadRequestException;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.SupportTicketRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRepository;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.ShipmentEventProducerService;
import com.logistics.platform.serviceImpl.NotificationServiceImpl;
import com.logistics.platform.serviceImpl.ShipmentAuditConsumerServiceImpl;
import com.logistics.platform.serviceImpl.ShipmentEventProducerServiceImpl;
import com.logistics.platform.serviceImpl.ShipmentNotificationConsumerServiceImpl;
import com.logistics.platform.serviceImpl.ShipmentServiceImpl;
import com.logistics.platform.serviceImpl.SupportTicketServiceImpl;
import com.logistics.platform.serviceImpl.TruckServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationFlowTests {

    @Mock
    private RabbitTemplate rabbitTemplate;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;
    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private TruckRepository truckRepository;
    @Mock
    private SupportTicketRepository supportTicketRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PaymentServiceClient paymentServiceClient;
    @Mock
    private NotificationService mockNotificationService;
    @Mock
    private ShipmentEventProducerService mockShipmentEventProducer;

    private ObjectMapper objectMapper;
    private NotificationServiceImpl realNotificationService;
    private ShipmentEventProducerServiceImpl realShipmentEventProducer;
    private ShipmentNotificationConsumerServiceImpl shipmentNotificationConsumer;
    private ShipmentAuditConsumerServiceImpl shipmentAuditConsumer;
    private ShipmentServiceImpl shipmentService;
    private TruckServiceImpl truckService;
    private SupportTicketServiceImpl supportTicketService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        realNotificationService = new NotificationServiceImpl(rabbitTemplate, objectMapper);
        realShipmentEventProducer = new ShipmentEventProducerServiceImpl(kafkaTemplate, objectMapper);
        ReflectionTestUtils.setField(realShipmentEventProducer, "shipmentEventsTopic", "shipment-events");

        shipmentNotificationConsumer = new ShipmentNotificationConsumerServiceImpl(mockNotificationService, objectMapper);
        shipmentAuditConsumer = new ShipmentAuditConsumerServiceImpl(auditLogService, objectMapper);

        shipmentService = new ShipmentServiceImpl(
                shipmentRepository, userRepository, truckRepository,
                auditLogService, mockNotificationService, paymentServiceClient, mockShipmentEventProducer
        );
        ReflectionTestUtils.setField(shipmentService, "razorpayKeyId", "rzp_test_123");
        truckService = new TruckServiceImpl(truckRepository, userRepository, auditLogService, mockNotificationService);
        supportTicketService = new SupportTicketServiceImpl(supportTicketRepository, userRepository, mockNotificationService);
    }

    @Test
    void notificationServicePublishesToRabbitMQ() {
        realNotificationService.sendEmail("user@example.com", "Subject", "Body");

        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.NOTIFICATION_EXCHANGE),
                eq(RabbitMQConfig.NOTIFICATION_ROUTING_KEY),
                contains("user@example.com")
        );
    }

    @Test
    void shipmentProducerPublishesToKafkaKeyedByShipmentId() {
        UUID shipmentId = UUID.randomUUID();
        when(kafkaTemplate.send(eq("shipment-events"), eq(shipmentId.toString()), any(String.class)))
                .thenReturn(new CompletableFuture<>());

        ShipmentEventPayload payload = ShipmentEventPayload.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType("SHIPMENT_BOOKED")
                .shipmentId(shipmentId)
                .trackingNumber("ER-K1")
                .build();

        realShipmentEventProducer.publish(payload);

        verify(kafkaTemplate).send(eq("shipment-events"), eq(shipmentId.toString()), contains("ER-K1"));
    }

    @Test
    void bookShipmentEmitsKafkaEventAndVerifyPaymentNotifiesCustomer() throws Exception {
        User customer = User.builder().name("Cust").email("cust@example.com").phone("9999999999").role(Role.ROLE_CUSTOMER).build();
        customer.setId(UUID.randomUUID());

        ShipmentItemDTO item = new ShipmentItemDTO();
        item.setItemName("Parcel");
        item.setQuantity(1);
        item.setWeightKg(BigDecimal.TEN);

        ShipmentCreateRequest createReq = new ShipmentCreateRequest();
        createReq.setPickupAddress("A");
        createReq.setPickupCity("Mumbai");
        createReq.setDropAddress("B");
        createReq.setDropCity("Delhi");
        createReq.setPaymentMode("ONLINE");
        createReq.setItems(List.of(item));

        when(userRepository.findByEmail("cust@example.com")).thenReturn(Optional.of(customer));
        when(paymentServiceClient.createPaymentOrder(any(), any(), eq("cust@example.com"), any()))
                .thenReturn(PaymentOrderResult.success(201, "{}", "order_1", "rzp_test_123"));
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> {
            Shipment s = inv.getArgument(0);
            if (s.getId() == null) s.setId(UUID.randomUUID());
            if (s.getTrackingNumber() == null) s.setTrackingNumber("ER-BOOK1");
            return s;
        });

        shipmentService.bookShipment(createReq, "cust@example.com");

        ArgumentCaptor<ShipmentEventPayload> captor = ArgumentCaptor.forClass(ShipmentEventPayload.class);
        verify(mockShipmentEventProducer).publish(captor.capture());
        assertEquals("SHIPMENT_BOOKED", captor.getValue().getEventType());

        String json = objectMapper.writeValueAsString(captor.getValue());
        shipmentNotificationConsumer.consumeShipmentEventForNotification(json);
        verify(mockNotificationService).sendEmail(eq("cust@example.com"), contains("Booking Confirmed"), any());

        shipmentAuditConsumer.consumeShipmentEventForAudit(json);
        verify(auditLogService).logAction(eq(customer.getId()), eq("SHIPMENT_CREATED"), eq("SHIPMENT"), eq(captor.getValue().getShipmentId()), any(), any());

        UUID shipmentId = UUID.randomUUID();
        Shipment existing = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-BOOK1")
                .estimatedCost(BigDecimal.valueOf(300))
                .paymentStatus(PaymentStatus.PENDING)
                .status(ShipmentStatus.PENDING)
                .build();
        existing.setId(shipmentId);

        PaymentVerifyRequest verifyReq = new PaymentVerifyRequest();
        verifyReq.setRazorpayOrderId("order_1");
        verifyReq.setRazorpayPaymentId("pay_1");
        verifyReq.setRazorpaySignature("sig_1");

        when(shipmentRepository.findById(shipmentId)).thenReturn(Optional.of(existing));
        when(paymentServiceClient.verifyPayment(shipmentId.toString(), "order_1", "pay_1", "sig_1")).thenReturn(true);

        shipmentService.verifyPayment(shipmentId, verifyReq);
        verify(mockNotificationService).sendEmail(eq("cust@example.com"), contains("Payment Receipt"), contains("pay_1"));
    }

    @Test
    void assignTruckKafkaConsumersNotifyCustomerDriverPartnerAndAudit() throws Exception {
        UUID shipmentId = UUID.randomUUID();
        UUID truckId = UUID.randomUUID();
        UUID partnerId = UUID.randomUUID();

        User customer = User.builder().name("Cust").email("cust@example.com").phone("111").role(Role.ROLE_CUSTOMER).build();
        customer.setId(UUID.randomUUID());
        User driver = User.builder().name("Driver").email("driver@example.com").phone("222").role(Role.ROLE_DRIVER).build();
        driver.setId(UUID.randomUUID());
        User partner = User.builder().name("Partner").email("partner@example.com").phone("333").role(Role.ROLE_PICKUP).build();
        partner.setId(partnerId);
        User admin = User.builder().name("Admin").email("admin@example.com").role(Role.ROLE_ADMIN).build();
        admin.setId(UUID.randomUUID());

        Truck truck = Truck.builder().owner(driver).registrationNumber("KA01AB1234").capacityTons(BigDecimal.TEN).isVerified(true).isAvailable(true).build();
        truck.setId(truckId);

        Shipment shipment = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-ASN1")
                .pickupAddress("Pickup")
                .pickupCity("Mumbai")
                .dropAddress("Drop")
                .dropCity("Pune")
                .totalWeightKg(BigDecimal.TEN)
                .status(ShipmentStatus.PENDING)
                .build();
        shipment.setId(shipmentId);

        when(shipmentRepository.findById(shipmentId)).thenReturn(Optional.of(shipment));
        when(truckRepository.findById(truckId)).thenReturn(Optional.of(truck));
        when(userRepository.findById(partnerId)).thenReturn(Optional.of(partner));
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> inv.getArgument(0));

        AssignmentRequest req = new AssignmentRequest();
        req.setTruckId(truckId);
        req.setPickupPartnerId(partnerId);

        shipmentService.assignTruck(shipmentId, req, admin, "127.0.0.1");

        ArgumentCaptor<ShipmentEventPayload> captor = ArgumentCaptor.forClass(ShipmentEventPayload.class);
        verify(mockShipmentEventProducer).publish(captor.capture());

        String json = objectMapper.writeValueAsString(captor.getValue());
        shipmentNotificationConsumer.consumeShipmentEventForNotification(json);
        verify(mockNotificationService).sendEmail(eq("cust@example.com"), contains("Assigned"), any());
        verify(mockNotificationService).sendEmail(eq("driver@example.com"), contains("New Load Assigned"), any());
        verify(mockNotificationService).sendEmail(eq("partner@example.com"), contains("New Pickup Task Assigned"), any());

        shipmentAuditConsumer.consumeShipmentEventForAudit(json);
        verify(auditLogService).logAction(eq(admin.getId()), eq("ASSIGN_TRUCK"), eq("SHIPMENT"), eq(shipmentId), contains("KA01AB1234"), eq("127.0.0.1"));
    }

    @Test
    void bulkAssignOverCapacityPublishesZeroKafkaEvents() {
        UUID truckId = UUID.randomUUID();
        UUID s1Id = UUID.randomUUID();
        User admin = User.builder().email("admin@example.com").role(Role.ROLE_ADMIN).build();
        User customer = User.builder().name("Cust").email("cust@example.com").build();
        User driver = User.builder().name("Driver").email("driver@example.com").build();

        Truck truck = Truck.builder().owner(driver).registrationNumber("KA01AB1234").capacityTons(BigDecimal.ONE).isVerified(true).build();
        truck.setId(truckId);

        Shipment s1 = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-HEAVY")
                .status(ShipmentStatus.PENDING)
                .totalWeightKg(BigDecimal.valueOf(1500))
                .build();
        s1.setId(s1Id);

        when(truckRepository.findById(truckId)).thenReturn(Optional.of(truck));
        when(shipmentRepository.findAllById(List.of(s1Id))).thenReturn(List.of(s1));

        BulkAssignmentRequest req = new BulkAssignmentRequest();
        req.setTruckId(truckId);
        req.setShipmentIds(List.of(s1Id));

        assertThrows(BadRequestException.class, () -> shipmentService.bulkAssign(req, admin, "127.0.0.1"));
        verify(mockShipmentEventProducer, never()).publish(any());
    }

    @Test
    void cancelStatusKafkaConsumersNotifyCustomerDriverPartner() throws Exception {
        UUID shipmentId = UUID.randomUUID();
        User customer = User.builder().name("Cust").email("cust@example.com").role(Role.ROLE_CUSTOMER).build();
        customer.setId(UUID.randomUUID());
        User driver = User.builder().name("Driver").email("driver@example.com").role(Role.ROLE_DRIVER).build();
        User partner = User.builder().name("Partner").email("partner@example.com").role(Role.ROLE_PICKUP).build();
        Truck truck = Truck.builder().owner(driver).registrationNumber("MH12AA1111").build();

        Shipment shipment = Shipment.builder()
                .customer(customer)
                .truck(truck)
                .pickupPartner(partner)
                .trackingNumber("ER-CAN1")
                .pickupCity("Mumbai")
                .dropCity("Delhi")
                .status(ShipmentStatus.ASSIGNED)
                .build();
        shipment.setId(shipmentId);

        when(shipmentRepository.findById(shipmentId)).thenReturn(Optional.of(shipment));
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> inv.getArgument(0));

        ShipmentStatusUpdateRequest req = new ShipmentStatusUpdateRequest();
        req.setStatus(ShipmentStatus.CANCELLED);
        req.setCancellationReason("No longer needed");

        shipmentService.updateStatus(shipmentId, req, customer, "127.0.0.1");

        ArgumentCaptor<ShipmentEventPayload> captor = ArgumentCaptor.forClass(ShipmentEventPayload.class);
        verify(mockShipmentEventProducer).publish(captor.capture());

        String json = objectMapper.writeValueAsString(captor.getValue());
        shipmentNotificationConsumer.consumeShipmentEventForNotification(json);
        verify(mockNotificationService).sendEmail(eq("cust@example.com"), contains("CANCELLED"), any());
        verify(mockNotificationService).sendEmail(eq("driver@example.com"), contains("Cancelled"), any());
        verify(mockNotificationService).sendEmail(eq("partner@example.com"), contains("Cancelled"), any());
    }

    @Test
    void truckVerifyAndTicketReplyNotifyOwners() {
        UUID truckId = UUID.randomUUID();
        User admin = User.builder().email("admin@example.com").role(Role.ROLE_ADMIN).build();
        User owner = User.builder().name("Owner").email("owner@example.com").build();
        Truck truck = Truck.builder().owner(owner).registrationNumber("DL01ZZ0001").capacityTons(BigDecimal.TEN).build();
        truck.setId(truckId);

        when(truckRepository.findById(truckId)).thenReturn(Optional.of(truck));
        when(truckRepository.save(any(Truck.class))).thenAnswer(inv -> inv.getArgument(0));

        truckService.verifyTruck(truckId, false, "Blurry RC", admin, "127.0.0.1");
        verify(mockNotificationService).sendEmail(eq("owner@example.com"), contains("Rejected"), contains("Blurry RC"));

        UUID ticketId = UUID.randomUUID();
        User raiser = User.builder().name("Raiser").email("raiser@example.com").role(Role.ROLE_CUSTOMER).build();
        raiser.setId(UUID.randomUUID());
        SupportTicket ticket = SupportTicket.builder()
                .raisedBy(raiser)
                .subject("Delay issue")
                .description("Delayed")
                .category("SHIPMENT")
                .status(SupportTicketStatus.OPEN)
                .build();
        ticket.setId(ticketId);

        when(supportTicketRepository.findById(ticketId)).thenReturn(Optional.of(ticket));
        when(supportTicketRepository.save(any(SupportTicket.class))).thenAnswer(inv -> inv.getArgument(0));

        SupportTicketReplyRequest replyReq = new SupportTicketReplyRequest();
        replyReq.setAdminReply("Dispatched today");
        replyReq.setStatus("RESOLVED");

        supportTicketService.replyToTicket(ticketId, replyReq);
        verify(mockNotificationService, times(1)).sendEmail(eq("raiser@example.com"), contains("Support Ticket Update"), contains("Dispatched today"));
        assertEquals(SupportTicketStatus.RESOLVED, ticket.getStatus());
    }
}
