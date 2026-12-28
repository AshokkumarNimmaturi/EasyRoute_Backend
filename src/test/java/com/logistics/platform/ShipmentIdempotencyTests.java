package com.logistics.platform;

import com.logistics.platform.client.PaymentOrderResult;
import com.logistics.platform.client.PaymentServiceClient;
import com.logistics.platform.dto.ShipmentItemDTO;
import com.logistics.platform.dto.request.ShipmentCreateRequest;
import com.logistics.platform.dto.response.ShipmentResponse;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.entity.PaymentStatus;
import com.logistics.platform.entity.User;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRepository;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.ShipmentEventProducerService;
import com.logistics.platform.serviceImpl.ShipmentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShipmentIdempotencyTests {

    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private TruckRepository truckRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private PaymentServiceClient paymentServiceClient;
    @Mock
    private ShipmentEventProducerService shipmentEventProducerService;

    private ShipmentServiceImpl shipmentService;

    @BeforeEach
    void setUp() {
        shipmentService = new ShipmentServiceImpl(
                shipmentRepository, userRepository, truckRepository,
                auditLogService, notificationService, paymentServiceClient, shipmentEventProducerService
        );
        ReflectionTestUtils.setField(shipmentService, "razorpayKeyId", "rzp_test_123");
    }

    @Test
    void bookShipmentSavesShipmentBeforeCallingPaymentServiceSoShipmentIdIsNonNull() {
        User customer = User.builder().name("Cust").email("cust@example.com").role(Role.ROLE_CUSTOMER).build();
        customer.setId(UUID.randomUUID());

        ShipmentItemDTO item = new ShipmentItemDTO();
        item.setItemName("Box");
        item.setQuantity(1);
        item.setWeightKg(BigDecimal.TEN);

        ShipmentCreateRequest req = new ShipmentCreateRequest();
        req.setPickupAddress("A");
        req.setPickupCity("Mumbai");
        req.setDropAddress("B");
        req.setDropCity("Delhi");
        req.setPaymentMode("ONLINE");
        req.setIdempotencyKey("  idemp_123  ");
        req.setItems(List.of(item));

        UUID assignedId = UUID.randomUUID();
        when(userRepository.findByEmail("cust@example.com")).thenReturn(Optional.of(customer));
        when(shipmentRepository.findByCustomerAndIdempotencyKey(customer, "idemp_123")).thenReturn(Optional.empty());
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> {
            Shipment s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(assignedId);
            }
            if (s.getTrackingNumber() == null) {
                s.setTrackingNumber("ER-IDEMP1");
            }
            return s;
        });
        when(paymentServiceClient.createPaymentOrder(eq(assignedId), any(), eq("cust@example.com"), eq("idemp_123")))
                .thenReturn(PaymentOrderResult.success(201, "{}", "order_idemp_1", "rzp_test_123"));

        ShipmentResponse resp = shipmentService.bookShipment(req, "cust@example.com");

        assertEquals(assignedId, resp.getId());
        assertEquals("order_idemp_1", resp.getRazorpayOrderId());
        ArgumentCaptor<UUID> idCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(paymentServiceClient).createPaymentOrder(idCaptor.capture(), any(), eq("cust@example.com"), eq("idemp_123"));
        assertNotNull(idCaptor.getValue());
        assertEquals(assignedId, idCaptor.getValue());
    }

    @Test
    void bookShipmentReturnsExistingShipmentForSameCustomerAndIdempotencyKey() {
        User customer = User.builder().name("Cust").email("cust@example.com").role(Role.ROLE_CUSTOMER).build();
        customer.setId(UUID.randomUUID());

        Shipment existing = Shipment.builder()
                .customer(customer)
                .trackingNumber("ER-EXISTING")
                .pickupAddress("A")
                .pickupCity("Mumbai")
                .dropAddress("B")
                .dropCity("Delhi")
                .totalWeightKg(BigDecimal.TEN)
                .estimatedCost(BigDecimal.valueOf(525))
                .status(ShipmentStatus.PENDING)
                .paymentStatus(PaymentStatus.PENDING)
                .razorpayOrderId("order_existing")
                .idempotencyKey("idemp_dup")
                .build();
        existing.setId(UUID.randomUUID());

        ShipmentCreateRequest req = new ShipmentCreateRequest();
        req.setIdempotencyKey("idemp_dup");

        when(userRepository.findByEmail("cust@example.com")).thenReturn(Optional.of(customer));
        when(shipmentRepository.findByCustomerAndIdempotencyKey(customer, "idemp_dup")).thenReturn(Optional.of(existing));

        ShipmentResponse resp = shipmentService.bookShipment(req, "cust@example.com");

        assertEquals(existing.getId(), resp.getId());
        assertEquals("order_existing", resp.getRazorpayOrderId());
        verify(paymentServiceClient, never()).createPaymentOrder(any(), any(), any(), any());
        verify(shipmentRepository, never()).save(any());
    }
}
