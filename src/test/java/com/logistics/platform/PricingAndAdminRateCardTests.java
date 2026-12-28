package com.logistics.platform;

import com.logistics.platform.client.PaymentServiceClient;
import com.logistics.platform.dto.ShipmentItemDTO;
import com.logistics.platform.dto.request.EstimateRequest;
import com.logistics.platform.dto.request.PricingCalculateRequest;
import com.logistics.platform.dto.request.RateCardRequest;
import com.logistics.platform.dto.response.EstimateResponse;
import com.logistics.platform.dto.response.PayoutSummaryResponse;
import com.logistics.platform.dto.response.PricingCalculateResponse;
import com.logistics.platform.dto.response.RateCardResponse;
import com.logistics.platform.entity.Courier;
import com.logistics.platform.entity.RateCard;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.entity.User;
import com.logistics.platform.entity.UserRateCard;
import com.logistics.platform.entity.ZoneType;
import com.logistics.platform.repository.CourierRepository;
import com.logistics.platform.repository.RateCardRepository;
import com.logistics.platform.repository.SellerContractRepository;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRateCardRepository;
import com.logistics.platform.repository.UserRepository;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.CourierRecommendationService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.PricingEngineService;
import com.logistics.platform.service.RateCardService;
import com.logistics.platform.service.ShipmentEventProducerService;
import com.logistics.platform.service.ZoneDetectionService;
import com.logistics.platform.serviceImpl.PricingEngineServiceImpl;
import com.logistics.platform.serviceImpl.RateCardServiceImpl;
import com.logistics.platform.serviceImpl.ShipmentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingAndAdminRateCardTests {

    @Mock
    private UserRateCardRepository userRateCardRepository;
    @Mock
    private RateCardRepository rateCardRepository;
    @Mock
    private CourierRepository courierRepository;
    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private ZoneDetectionService zoneDetectionService;
    @Mock
    private CourierRecommendationService courierRecommendationService;
    @Mock
    private SellerContractRepository sellerContractRepository;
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

    private RateCardServiceImpl rateCardService;
    private PricingEngineServiceImpl pricingEngineService;

    @BeforeEach
    void setUp() {
        rateCardService = new RateCardServiceImpl(
                userRateCardRepository, rateCardRepository, courierRepository, shipmentRepository
        );
        pricingEngineService = new PricingEngineServiceImpl(
                zoneDetectionService, courierRecommendationService, courierRepository,
                rateCardRepository, sellerContractRepository, userRepository, rateCardService
        );
    }

    @Test
    void adminUpdatesShippingRateCardAndPricingEngineUsesNewRates() {
        UUID courierId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        Courier courier = Courier.builder().name("Delhivery").active(true).avgDeliveryDays(3).build();
        courier.setId(courierId);

        RateCard existing = RateCard.builder()
                .courier(courier)
                .zoneType(ZoneType.NATIONAL)
                .weightFrom(BigDecimal.ZERO)
                .weightTo(BigDecimal.valueOf(500))
                .basePrice(BigDecimal.valueOf(50))
                .additionalWeightPrice(BigDecimal.valueOf(20))
                .fuelPercentage(BigDecimal.TEN)
                .gstPercentage(BigDecimal.valueOf(18))
                .active(true)
                .build();
        existing.setId(cardId);

        when(rateCardRepository.findById(cardId)).thenReturn(Optional.of(existing));
        when(courierRepository.findById(courierId)).thenReturn(Optional.of(courier));
        when(rateCardRepository.save(any(RateCard.class))).thenAnswer(inv -> inv.getArgument(0));

        RateCardRequest updateReq = new RateCardRequest();
        updateReq.setCourierId(courierId);
        updateReq.setZoneType(ZoneType.NATIONAL);
        updateReq.setWeightFrom(BigDecimal.ZERO);
        updateReq.setWeightTo(BigDecimal.valueOf(500));
        updateReq.setBasePrice(BigDecimal.valueOf(100));
        updateReq.setAdditionalWeightPrice(BigDecimal.valueOf(30));
        updateReq.setFuelPercentage(BigDecimal.TEN);
        updateReq.setGstPercentage(BigDecimal.valueOf(18));
        updateReq.setActive(true);

        RateCardResponse updated = rateCardService.updateShippingRateCard(cardId, updateReq);
        assertEquals(BigDecimal.valueOf(100), updated.getBasePrice());
        assertEquals(BigDecimal.valueOf(30), updated.getAdditionalWeightPrice());
        verify(rateCardRepository).save(existing);

        // Now verify PricingEngine uses basePrice=100 + 2 extra kg * 30 = 160 freight, +10% fuel (16)=176, +18% GST (31.68)=207.68
        when(zoneDetectionService.detectZone("400001", "110001")).thenReturn(ZoneType.NATIONAL);
        when(rateCardRepository.findByZoneTypeAndActiveTrue(ZoneType.NATIONAL)).thenReturn(List.of(existing));
        when(courierRecommendationService.recommendCouriers(any(), any())).thenAnswer(inv -> inv.getArgument(0));

        PricingCalculateRequest calcReq = new PricingCalculateRequest();
        calcReq.setPickupPincode("400001");
        calcReq.setDeliveryPincode("110001");
        calcReq.setActualWeight(BigDecimal.valueOf(3));
        calcReq.setPaymentMode("PREPAID");

        PricingCalculateResponse calcRes = pricingEngineService.calculatePricing(calcReq);
        assertEquals(ZoneType.NATIONAL, calcRes.getZone());
        assertEquals(new BigDecimal("160.00"), calcRes.getCourierOptions().get(0).getFreight());
        assertEquals(new BigDecimal("16.00"), calcRes.getCourierOptions().get(0).getFuelCharge());
        assertEquals(new BigDecimal("31.68"), calcRes.getCourierOptions().get(0).getGstCharge());
        assertEquals(new BigDecimal("207.68"), calcRes.getCourierOptions().get(0).getTotal());
    }

    @Test
    void shipmentEstimateUsesUnifiedPricingEngineAndReturnsBreakdown() {
        Courier courier = Courier.builder().name("Ekart").active(true).avgDeliveryDays(2).build();
        courier.setId(UUID.randomUUID());

        RateCard card = RateCard.builder()
                .courier(courier)
                .zoneType(ZoneType.LOCAL)
                .weightFrom(BigDecimal.ZERO)
                .weightTo(BigDecimal.valueOf(100))
                .basePrice(BigDecimal.valueOf(80))
                .additionalWeightPrice(BigDecimal.valueOf(25))
                .fuelPercentage(BigDecimal.ZERO)
                .gstPercentage(BigDecimal.valueOf(18))
                .active(true)
                .build();

        when(zoneDetectionService.detectZone("560001", "560001")).thenReturn(ZoneType.LOCAL);
        when(rateCardRepository.findByZoneTypeAndActiveTrue(ZoneType.LOCAL)).thenReturn(List.of(card));
        when(courierRecommendationService.recommendCouriers(any(), any())).thenAnswer(inv -> inv.getArgument(0));

        ShipmentServiceImpl shipmentService = new ShipmentServiceImpl(
                shipmentRepository, userRepository, truckRepository, auditLogService,
                notificationService, paymentServiceClient, shipmentEventProducerService, pricingEngineService
        );

        ShipmentItemDTO item = new ShipmentItemDTO();
        item.setItemName("Electronics");
        item.setQuantity(1);
        item.setWeightKg(BigDecimal.valueOf(2));

        EstimateRequest estReq = EstimateRequest.builder()
                .pickupCity("Bangalore")
                .dropCity("Bangalore")
                .pickupPincode("560001")
                .dropPincode("560001")
                .paymentMode("ONLINE")
                .items(List.of(item))
                .build();

        EstimateResponse resp = shipmentService.calculateEstimate(estReq);
        assertEquals("LOCAL", resp.getZone());
        assertEquals("Ekart", resp.getCourierName());
        assertEquals(new BigDecimal("105.00"), resp.getFreight());
        assertEquals(new BigDecimal("123.90"), resp.getEstimatedCost());
    }

    @Test
    void payoutSummaryComputesDriverAndPickupEarningsFromUserRateCard() {
        User driver = User.builder().name("Driver").email("d@example.com").role(Role.ROLE_DRIVER).build();
        driver.setId(UUID.randomUUID());

        UserRateCard adminCard = UserRateCard.builder()
                .targetRole(Role.ROLE_ADMIN)
                .commissionPercentage(BigDecimal.valueOf(15))
                .active(true)
                .build();
        UserRateCard driverCard = UserRateCard.builder()
                .targetRole(Role.ROLE_DRIVER)
                .baseFare(BigDecimal.valueOf(100))
                .commissionPercentage(BigDecimal.valueOf(50))
                .active(true)
                .build();

        Shipment delivered = Shipment.builder()
                .trackingNumber("ER-D1")
                .pickupCity("Mumbai")
                .dropCity("Pune")
                .totalWeightKg(BigDecimal.TEN)
                .gstCharge(BigDecimal.valueOf(180)) // Pre-GST subTotal = 1000.00
                .estimatedCost(BigDecimal.valueOf(1180))
                .status(ShipmentStatus.DELIVERED)
                .actualDeliveryTime(LocalDateTime.now())
                .build();
        delivered.setId(UUID.randomUUID());

        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_ADMIN)).thenReturn(List.of(adminCard));
        when(userRateCardRepository.findByUserIdAndActiveTrue(driver.getId())).thenReturn(Optional.empty());
        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_DRIVER)).thenReturn(List.of(driverCard));
        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_PICKUP)).thenReturn(List.of());
        when(shipmentRepository.findByTruck_Owner(driver)).thenReturn(List.of(delivered));

        PayoutSummaryResponse summary = rateCardService.getPayoutSummaryForUser(driver);
        assertNotNull(summary);
        assertEquals(new BigDecimal("1000.00"), summary.getGrossEarnings());
        assertEquals(new BigDecimal("400.00"), summary.getPlatformFee()); // 1000 - 600 driverPayout
        assertEquals(new BigDecimal("600.00"), summary.getNetEarnings()); // 100 base + 50% of 1000 pre-GST
        assertEquals(1, summary.getCompletedJobs());
    }

    @Test
    void splitNeverExceedsSubTotalOnSmallShipmentAndGuaranteesMinAdminMargin() {
        UserRateCard adminCard = UserRateCard.builder()
                .targetRole(Role.ROLE_ADMIN)
                .commissionPercentage(BigDecimal.valueOf(15))
                .active(true)
                .build();
        UserRateCard driverCard = UserRateCard.builder()
                .targetRole(Role.ROLE_DRIVER)
                .baseFare(BigDecimal.valueOf(100))
                .commissionPercentage(BigDecimal.valueOf(50))
                .active(true)
                .build();
        UserRateCard pickupCard = UserRateCard.builder()
                .targetRole(Role.ROLE_PICKUP)
                .fixedFee(BigDecimal.valueOf(50))
                .active(true)
                .build();

        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_ADMIN)).thenReturn(List.of(adminCard));
        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_DRIVER)).thenReturn(List.of(driverCard));
        when(userRateCardRepository.findByTargetRoleAndActiveTrue(Role.ROLE_PICKUP)).thenReturn(List.of(pickupCard));

        // Small shipment: pre-GST subTotal = 100.00, GST = 18.00
        // Admin min margin = 15.00, payoutPool = 85.00, pickup = 50.00, driver capped at 35.00
        RateCardService.RevenueSplit split = rateCardService.calculateShipmentSplit(
                BigDecimal.valueOf(100), BigDecimal.valueOf(18), null, null, true
        );
        assertEquals(new BigDecimal("100.00"), split.preGstSubTotal());
        assertEquals(new BigDecimal("18.00"), split.gstAmount());
        assertEquals(new BigDecimal("50.00"), split.pickupPayout());
        assertEquals(new BigDecimal("35.00"), split.driverPayout());
        assertEquals(new BigDecimal("15.00"), split.platformProfit());
        assertEquals(split.preGstSubTotal(), split.driverPayout().add(split.pickupPayout()).add(split.platformProfit()));
    }
}
