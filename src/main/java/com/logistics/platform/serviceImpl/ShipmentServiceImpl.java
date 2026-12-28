package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.PricingEngineService;
import com.logistics.platform.service.RateCardService;
import com.logistics.platform.service.ShipmentEventProducerService;
import com.logistics.platform.service.ShipmentService;

import com.logistics.platform.client.PaymentServiceClient;
import com.logistics.platform.client.PaymentOrderResult;
import com.logistics.platform.dto.ShipmentEventPayload;
import com.logistics.platform.dto.ShipmentItemDTO;
import com.logistics.platform.dto.request.AssignmentRequest;
import com.logistics.platform.dto.request.BulkAssignmentRequest;
import com.logistics.platform.dto.request.PricingCalculateRequest;
import com.logistics.platform.dto.request.ShipmentCreateRequest;
import com.logistics.platform.dto.request.ShipmentStatusUpdateRequest;
import com.logistics.platform.dto.response.CourierOption;
import com.logistics.platform.dto.response.PricingCalculateResponse;
import com.logistics.platform.dto.response.ShipmentResponse;
import com.logistics.platform.entity.*;
import com.logistics.platform.exception.BadRequestException;
import com.logistics.platform.exception.ResourceNotFoundException;
import com.logistics.platform.exception.ServiceUnavailableException;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ShipmentServiceImpl implements ShipmentService {

    private final ShipmentRepository shipmentRepository;
    private final UserRepository userRepository;
    private final TruckRepository truckRepository;
    private final AuditLogService AuditLogService;
    private final NotificationService notificationService;
    private final PaymentServiceClient paymentServiceClient;
    private final ShipmentEventProducerService shipmentEventProducerService;
    private final PricingEngineService pricingEngineService;
    private final RateCardService rateCardService;
    private final com.logistics.platform.service.DistanceService distanceService;

    public ShipmentServiceImpl(
            ShipmentRepository shipmentRepository,
            UserRepository userRepository,
            TruckRepository truckRepository,
            AuditLogService auditLogService,
            NotificationService notificationService,
            PaymentServiceClient paymentServiceClient,
            ShipmentEventProducerService shipmentEventProducerService) {
        this(shipmentRepository, userRepository, truckRepository, auditLogService,
                notificationService, paymentServiceClient, shipmentEventProducerService, null, null, null);
    }

    public ShipmentServiceImpl(
            ShipmentRepository shipmentRepository,
            UserRepository userRepository,
            TruckRepository truckRepository,
            AuditLogService auditLogService,
            NotificationService notificationService,
            PaymentServiceClient paymentServiceClient,
            ShipmentEventProducerService shipmentEventProducerService,
            @Nullable PricingEngineService pricingEngineService) {
        this(shipmentRepository, userRepository, truckRepository, auditLogService,
                notificationService, paymentServiceClient, shipmentEventProducerService, pricingEngineService, null, null);
    }

    public ShipmentServiceImpl(
            ShipmentRepository shipmentRepository,
            UserRepository userRepository,
            TruckRepository truckRepository,
            AuditLogService auditLogService,
            NotificationService notificationService,
            PaymentServiceClient paymentServiceClient,
            ShipmentEventProducerService shipmentEventProducerService,
            @Nullable PricingEngineService pricingEngineService,
            @Nullable RateCardService rateCardService) {
        this(shipmentRepository, userRepository, truckRepository, auditLogService,
                notificationService, paymentServiceClient, shipmentEventProducerService, pricingEngineService, rateCardService, null);
    }

    @Autowired
    public ShipmentServiceImpl(
            ShipmentRepository shipmentRepository,
            UserRepository userRepository,
            TruckRepository truckRepository,
            AuditLogService auditLogService,
            NotificationService notificationService,
            PaymentServiceClient paymentServiceClient,
            ShipmentEventProducerService shipmentEventProducerService,
            @Nullable PricingEngineService pricingEngineService,
            @Nullable RateCardService rateCardService,
            @Nullable com.logistics.platform.service.DistanceService distanceService) {
        this.shipmentRepository = shipmentRepository;
        this.userRepository = userRepository;
        this.truckRepository = truckRepository;
        this.AuditLogService = auditLogService;
        this.notificationService = notificationService;
        this.paymentServiceClient = paymentServiceClient;
        this.shipmentEventProducerService = shipmentEventProducerService;
        this.pricingEngineService = pricingEngineService;
        this.rateCardService = rateCardService;
        this.distanceService = distanceService;
    }

    @Value("${razorpay.key.id}")
    private String razorpayKeyId;

    @Value("${razorpay.key.secret}")
    private String razorpayKeySecret;

    @Transactional
    public ShipmentResponse bookShipment(ShipmentCreateRequest request, String customerEmail) {
        User customer = userRepository.findByEmail(customerEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));

        if (customer.getRole() != Role.ROLE_CUSTOMER) {
            throw new BadRequestException("Only users with role CUSTOMER can book shipments");
        }

        String idempotencyKey = (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank())
                ? request.getIdempotencyKey().trim()
                : null;

        // 1. Idempotency Check (scoped to customer): Prevent duplicate bookings/charges
        if (idempotencyKey != null) {
            java.util.Optional<Shipment> existing = shipmentRepository.findByCustomerAndIdempotencyKey(customer, idempotencyKey);
            if (existing.isPresent()) {
                ShipmentResponse resp = mapToResponse(existing.get());
                resp.setPaymentGatewayStatusCode(200);
                resp.setPaymentGatewayResponseBody("{\"idempotent\": true, \"message\": \"Duplicate request intercepted. Returning existing shipment.\"}");
                resp.setPaymentGatewayFallbackActive(false);
                return resp;
            }
        }

        // Calculate total weight and estimate cost using unified Pricing Engine & Rate Cards
        com.logistics.platform.dto.response.EstimateResponse estimate = calculateEstimate(
                com.logistics.platform.dto.request.EstimateRequest.builder()
                        .pickupCity(request.getPickupCity())
                        .dropCity(request.getDropCity())
                        .pickupPincode(request.getPickupPincode())
                        .dropPincode(request.getDropPincode())
                        .paymentMode(request.getPaymentMode())
                        .courierId(request.getCourierId())
                        .items(request.getItems())
                        .build()
        );

        BigDecimal distance = estimate.getDistanceKm();
        BigDecimal totalWeight = estimate.getTotalWeightKg();
        BigDecimal estimatedCost = estimate.getEstimatedCost();

        BigDecimal pickupLat = request.getPickupLat();
        BigDecimal pickupLng = request.getPickupLng();
        BigDecimal dropLat = request.getDropLat();
        BigDecimal dropLng = request.getDropLng();
        if (distanceService != null) {
            if ((pickupLat == null || pickupLng == null) && request.getPickupPincode() != null) {
                var loc = distanceService.resolvePincode(request.getPickupPincode());
                if (loc.isPresent() && loc.get().getLatitude() != null && loc.get().getLongitude() != null) {
                    pickupLat = loc.get().getLatitude();
                    pickupLng = loc.get().getLongitude();
                }
            }
            if ((dropLat == null || dropLng == null) && request.getDropPincode() != null) {
                var loc = distanceService.resolvePincode(request.getDropPincode());
                if (loc.isPresent() && loc.get().getLatitude() != null && loc.get().getLongitude() != null) {
                    dropLat = loc.get().getLatitude();
                    dropLng = loc.get().getLongitude();
                }
            }
        }

        Shipment shipment = Shipment.builder()
                .customer(customer)
                .pickupAddress(request.getPickupAddress())
                .pickupCity(request.getPickupCity())
                .pickupPincode(request.getPickupPincode())
                .dropAddress(request.getDropAddress())
                .dropCity(request.getDropCity())
                .dropPincode(request.getDropPincode())
                .pickupLat(pickupLat)
                .pickupLng(pickupLng)
                .dropLat(dropLat)
                .dropLng(dropLng)
                .distanceKm(distance != null && distance.compareTo(BigDecimal.ZERO) > 0
                        ? distance
                        : request.getDistanceKm())
                .totalWeightKg(totalWeight)
                .freightCharge(estimate.getFreight())
                .fuelCharge(estimate.getFuelCharge())
                .codCharge(estimate.getCodCharge())
                .remoteCharge(estimate.getRemoteCharge())
                .gstCharge(estimate.getGstCharge())
                .estimatedCost(estimatedCost)
                .status(ShipmentStatus.PENDING)
                .paymentStatus(PaymentStatus.PENDING)
                .paymentMode(request.getPaymentMode() != null ? request.getPaymentMode().toUpperCase() : "ONLINE")
                .idempotencyKey(idempotencyKey)
                .scheduledPickupTime(request.getScheduledPickupTime())
                .items(new ArrayList<>())
                .build();

        // Snapshot initial driver/platform revenue split at booking time (pickupPayout=0 until pickup partner assigned)
        applyRevenueSplitSnapshot(shipment);

        // Save items
        if (request.getItems() != null && !request.getItems().isEmpty()) {
            request.getItems().forEach(itemDto -> {
                ShipmentItem item = ShipmentItem.builder()
                        .itemName(itemDto.getItemName())
                        .quantity(itemDto.getQuantity())
                        .weightKg(itemDto.getWeightKg())
                        .description(itemDto.getDescription())
                        .fragile(itemDto.isFragile())
                        .build();
                shipment.addItem(item);
            });
        }

        // Persist shipment first so its generated UUID is available for PaymentService
        Shipment savedShipment = shipmentRepository.save(shipment);

        // 2. Call Decoupled Payment Microservice with Fallback
        PaymentOrderResult paymentResult = null;
        if ("ONLINE".equals(savedShipment.getPaymentMode())) {
            paymentResult = paymentServiceClient.createPaymentOrder(
                    savedShipment.getId(),
                    estimatedCost,
                    customer.getEmail(),
                    idempotencyKey
            );

            if (paymentResult.isSuccess()) {
                savedShipment.setRazorpayOrderId(paymentResult.getOrderId());
                savedShipment.setPaymentStatus(PaymentStatus.PENDING);
                savedShipment = shipmentRepository.save(savedShipment);
            } else {
                // FAIL-FAST POLICY: Return HTTP 503 if payment service is down (transaction rolls back savedShipment)
                throw new ServiceUnavailableException("Payment Service is currently unavailable (503). Shipment booking rejected. Please try again later.");
            }
        }

        shipmentEventProducerService.publish(
                baseEvent("SHIPMENT_BOOKED", savedShipment, customer.getId(), "0.0.0.0").build()
        );

        ShipmentResponse response = mapToResponse(savedShipment);
        if (paymentResult != null) {
            response.setPaymentGatewayStatusCode(paymentResult.getHttpStatusCode());
            response.setPaymentGatewayResponseBody(paymentResult.getRawResponseBody());
            response.setPaymentGatewayFallbackActive(paymentResult.isFallbackActive());
            if (paymentResult.getRazorpayKeyId() != null) {
                response.setRazorpayKey(paymentResult.getRazorpayKeyId());
            }
        }
        return response;
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public void verifyPayment(UUID shipmentId, com.logistics.platform.dto.request.PaymentVerifyRequest request) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        boolean status;
        try {
            status = paymentServiceClient.verifyPayment(
                    shipmentId.toString(),
                    request.getRazorpayOrderId(),
                    request.getRazorpayPaymentId(),
                    request.getRazorpaySignature()
            );
        } catch (Exception e) {
            throw new BadRequestException("Payment verification failed: " + e.getMessage());
        }

        if (status) {
            shipment.setPaymentStatus(PaymentStatus.SUCCESS);
            shipment.setPaymentId(request.getRazorpayPaymentId());
            shipment.setPaymentSignature(request.getRazorpaySignature());
            shipmentRepository.save(shipment);
            AuditLogService.logAction(shipment.getCustomer(), "PAYMENT_SUCCESS", "SHIPMENT", shipment.getId(), "Payment verified successfully via Payment Microservice", "0.0.0.0");
            sendPaymentNotification(shipment, true, request.getRazorpayPaymentId());
        } else {
            shipment.setPaymentStatus(PaymentStatus.FAILED);
            shipmentRepository.save(shipment);
            sendPaymentNotification(shipment, false, request.getRazorpayPaymentId());
            throw new BadRequestException("Payment verification failed by Payment Service");
        }
    }

    @Transactional(readOnly = true)
    public List<ShipmentResponse> getMyShipments(String email, ShipmentStatus status) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<Shipment> shipments;
        if (user.getRole() == Role.ROLE_CUSTOMER) {
            if (status != null) {
                shipments = shipmentRepository.findByCustomerAndStatus(user, status);
            } else {
                shipments = shipmentRepository.findByCustomer(user);
            }
        } else if (user.getRole() == Role.ROLE_DRIVER) {
            shipments = shipmentRepository.findByTruck_Owner(user);
        } else if (user.getRole() == Role.ROLE_PICKUP) {
            shipments = shipmentRepository.findByPickupPartner(user);
        } else {
            if (status != null) {
                shipments = shipmentRepository.findByStatus(status);
            } else {
                shipments = shipmentRepository.findAll();
            }
        }

        return shipments.stream().map(this::mapToResponse).collect(Collectors.toList());
    }

    public ShipmentResponse getShipmentDetail(UUID id, String email) {
        Shipment shipment = shipmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // Access checks: Admin, Customer who booked it, Driver assigned, or Pickup
        // Partner assigned
        boolean authorized = user.getRole() == Role.ROLE_ADMIN ||
                shipment.getCustomer().getId().equals(user.getId()) ||
                (shipment.getTruck() != null && shipment.getTruck().getOwner().getId().equals(user.getId())) ||
                (shipment.getPickupPartner() != null && shipment.getPickupPartner().getId().equals(user.getId()));

        if (!authorized) {
            throw new BadRequestException("You are not authorized to view this shipment");
        }

        return mapToResponse(shipment);
    }

    @Transactional
    public ShipmentResponse assignTruck(UUID shipmentId, AssignmentRequest request, User admin, String ipAddress) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        if (shipment.getStatus() != ShipmentStatus.PENDING) {
            throw new BadRequestException("Truck can only be assigned to PENDING shipments");
        }

        Truck truck = truckRepository.findById(request.getTruckId())
                .orElseThrow(() -> new ResourceNotFoundException("Truck not found"));

        if (!truck.isVerified()) {
            throw new BadRequestException("Cannot assign shipment to an unverified truck");
        }

        if (!truck.isAvailable()) {
            throw new BadRequestException("Truck is currently marked as unavailable");
        }

        shipment.setTruck(truck);
        shipment.setStatus(ShipmentStatus.ASSIGNED);

        if (request.getPickupPartnerId() != null) {
            User partner = userRepository.findById(request.getPickupPartnerId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pickup partner not found"));
            if (partner.getRole() != Role.ROLE_PICKUP) {
                throw new BadRequestException("Selected user is not a pickup partner");
            }
            shipment.setPickupPartner(partner);
        }

        applyRevenueSplitSnapshot(shipment);
        Shipment savedShipment = shipmentRepository.save(shipment);

        shipmentEventProducerService.publish(
                baseEvent("TRUCK_ASSIGNED", savedShipment, admin.getId(), ipAddress)
                        .bulkAssignment(false)
                        .build()
        );

        return mapToResponse(savedShipment);
    }

    @Transactional
    public List<ShipmentResponse> bulkAssign(BulkAssignmentRequest request, User admin, String ipAddress) {
        Truck truck = truckRepository.findById(request.getTruckId())
                .orElseThrow(() -> new ResourceNotFoundException("Truck not found"));

        if (!truck.isVerified()) {
            throw new BadRequestException("Cannot assign to an unverified truck");
        }

        List<Shipment> shipments = shipmentRepository.findAllById(request.getShipmentIds());
        if (shipments.size() != request.getShipmentIds().size()) {
            throw new BadRequestException("Some shipment IDs were not found");
        }

        // Validate status and truck capacity BEFORE saving or sending notifications
        BigDecimal totalConsolidatedWeight = BigDecimal.ZERO;
        for (Shipment shipment : shipments) {
            if (shipment.getStatus() != ShipmentStatus.PENDING) {
                throw new BadRequestException("Shipment " + shipment.getId() + " is not PENDING");
            }
            totalConsolidatedWeight = totalConsolidatedWeight.add(shipment.getTotalWeightKg());
        }

        BigDecimal capacityKg = truck.getCapacityTons().multiply(BigDecimal.valueOf(1000));
        if (totalConsolidatedWeight.compareTo(capacityKg) > 0) {
            throw new BadRequestException("Consolidated shipment weight (" + totalConsolidatedWeight +
                    " kg) exceeds truck capacity (" + capacityKg + " kg)");
        }

        List<ShipmentResponse> responses = new ArrayList<>();
        for (Shipment shipment : shipments) {
            shipment.setTruck(truck);
            shipment.setStatus(ShipmentStatus.ASSIGNED);
            applyRevenueSplitSnapshot(shipment);
            Shipment saved = shipmentRepository.save(shipment);

            shipmentEventProducerService.publish(
                    baseEvent("TRUCK_ASSIGNED", saved, admin.getId(), ipAddress)
                            .bulkAssignment(true)
                            .build()
            );

            responses.add(mapToResponse(saved));
        }

        return responses;
    }

    @Transactional
    public ShipmentResponse updateStatus(UUID shipmentId, ShipmentStatusUpdateRequest request, User user,
            String ipAddress) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        ShipmentStatus current = shipment.getStatus();
        ShipmentStatus target = request.getStatus();

        if (current == target) {
            return mapToResponse(shipment);
        }

        // Check permission based on roles and target states
        if (user.getRole() == Role.ROLE_CUSTOMER) {
            // Customer can only cancel from PENDING or ASSIGNED
            if (target == ShipmentStatus.CANCELLED) {
                if (current != ShipmentStatus.PENDING && current != ShipmentStatus.ASSIGNED) {
                    throw new BadRequestException("Customer can only cancel PENDING or ASSIGNED shipments");
                }
                shipment.setCancellationReason(request.getCancellationReason());
            } else {
                throw new BadRequestException("Customers can only cancel shipments");
            }
        } else if (user.getRole() == Role.ROLE_DRIVER) {
            // Drivers can transition to: PICKED, IN_TRANSIT, DELIVERED
            boolean isAssignedDriver = shipment.getTruck() != null
                    && shipment.getTruck().getOwner().getId().equals(user.getId());
            if (!isAssignedDriver) {
                throw new BadRequestException("You are not the assigned driver for this shipment");
            }

            if (target == ShipmentStatus.PICKED) {
                if (current != ShipmentStatus.ASSIGNED) {
                    throw new BadRequestException("Cannot update to PICKED from current status: " + current);
                }
                shipment.setActualPickupTime(LocalDateTime.now());
            } else if (target == ShipmentStatus.IN_TRANSIT) {
                if (current != ShipmentStatus.PICKED && current != ShipmentStatus.ASSIGNED) {
                    throw new BadRequestException("Cannot update to IN_TRANSIT from current status: " + current);
                }
                if (shipment.getActualPickupTime() == null) {
                    shipment.setActualPickupTime(LocalDateTime.now());
                }
            } else if (target == ShipmentStatus.DELIVERED) {
                if (current != ShipmentStatus.IN_TRANSIT) {
                    throw new BadRequestException("Cannot update to DELIVERED from current status: " + current);
                }
                shipment.setActualDeliveryTime(LocalDateTime.now());
                if (shipment.getPlatformProfit() == null) {
                    applyRevenueSplitSnapshot(shipment);
                }
            } else {
                throw new BadRequestException("Driver is not allowed to transition shipment to: " + target);
            }
        } else if (user.getRole() == Role.ROLE_PICKUP) {
            // Pickup partners can transition ASSIGNED -> PICKED (confirm pickup) and PICKED
            // -> IN_TRANSIT (handover)
            boolean isAssignedPartner = shipment.getPickupPartner() != null
                    && shipment.getPickupPartner().getId().equals(user.getId());
            if (!isAssignedPartner) {
                throw new BadRequestException("You are not the assigned pickup partner for this shipment");
            }

            if (target == ShipmentStatus.PICKED) {
                if (current != ShipmentStatus.ASSIGNED) {
                    throw new BadRequestException("Cannot update to PICKED from current status: " + current);
                }
                shipment.setActualPickupTime(LocalDateTime.now());
            } else if (target == ShipmentStatus.IN_TRANSIT) {
                if (current != ShipmentStatus.PICKED) {
                    throw new BadRequestException("Cannot transition handover to truck (IN_TRANSIT) before picking up");
                }
            } else {
                throw new BadRequestException("Pickup partner is not allowed to transition shipment to: " + target);
            }
        } else if (user.getRole() == Role.ROLE_ADMIN) {
            // Admin can transition anything. If cancelled, log the cancellation.
            if (target == ShipmentStatus.CANCELLED) {
                shipment.setCancellationReason(request.getCancellationReason() != null ? request.getCancellationReason()
                        : "Cancelled by admin");
            } else if (target == ShipmentStatus.ASSIGNED) {
                if (shipment.getTruck() == null) {
                    throw new BadRequestException("Cannot transition status to ASSIGNED without assigning a truck");
                }
            } else if (target == ShipmentStatus.PICKED) {
                shipment.setActualPickupTime(LocalDateTime.now());
            } else if (target == ShipmentStatus.DELIVERED) {
                shipment.setActualDeliveryTime(LocalDateTime.now());
            }
        }

        shipment.setStatus(target);
        Shipment saved = shipmentRepository.save(shipment);

        boolean adminCancelled = user.getRole() == Role.ROLE_ADMIN && target == ShipmentStatus.CANCELLED;
        shipmentEventProducerService.publish(
                baseEvent("SHIPMENT_STATUS_CHANGED", saved, user.getId(), ipAddress)
                        .oldStatus(current)
                        .newStatus(target)
                        .adminCancelled(adminCancelled)
                        .build()
        );

        return mapToResponse(saved);
    }

    public List<ShipmentResponse> getUnassignedShipments() {
        return shipmentRepository.findByStatus(ShipmentStatus.PENDING)
                .stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public List<ShipmentResponse> findConsolidationCandidates(UUID shipmentId) {
        Shipment baseShipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        if (baseShipment.getStatus() != ShipmentStatus.PENDING) {
            throw new BadRequestException("Shipment must be PENDING to check route consolidation");
        }

        return shipmentRepository.findByStatusAndPickupCityAndDropCity(
                ShipmentStatus.PENDING, baseShipment.getPickupCity(), baseShipment.getDropCity()).stream()
                .filter(s -> !s.getId().equals(shipmentId))
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public ShipmentResponse assignPickupPartner(UUID shipmentId, UUID partnerId) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));

        if (shipment.getStatus() != ShipmentStatus.ASSIGNED) {
            throw new BadRequestException("Shipment must be ASSIGNED to a truck before assigning a pickup partner");
        }

        User partner = userRepository.findById(partnerId)
                .orElseThrow(() -> new ResourceNotFoundException("Pickup partner not found"));

        if (partner.getRole() != Role.ROLE_PICKUP) {
            throw new BadRequestException("Selected user is not a pickup partner");
        }

        shipment.setPickupPartner(partner);
        applyRevenueSplitSnapshot(shipment);
        Shipment saved = shipmentRepository.save(shipment);
        UUID actorId = saved.getTruck() != null && saved.getTruck().getOwner() != null
                ? saved.getTruck().getOwner().getId()
                : partner.getId();
        shipmentEventProducerService.publish(
                baseEvent("PICKUP_PARTNER_ASSIGNED", saved, actorId, "0.0.0.0").build()
        );
        return mapToResponse(saved);
    }

    private ShipmentResponse mapToResponse(Shipment shipment) {
        List<ShipmentItemDTO> itemDTOs = shipment.getItems().stream()
                .map(item -> ShipmentItemDTO.builder()
                        .id(item.getId())
                        .itemName(item.getItemName())
                        .quantity(item.getQuantity())
                        .weightKg(item.getWeightKg())
                        .description(item.getDescription())
                        .fragile(item.isFragile())
                        .build())
                .collect(Collectors.toList());

        ShipmentResponse response = ShipmentResponse.builder()
                .id(shipment.getId())
                .trackingNumber(shipment.getTrackingNumber())
                .customerId(shipment.getCustomer().getId())
                .customerName(shipment.getCustomer().getName())
                .customerPhone(shipment.getCustomer().getPhone())
                .truckId(shipment.getTruck() != null ? shipment.getTruck().getId() : null)
                .truckRegistrationNumber(
                        shipment.getTruck() != null ? shipment.getTruck().getRegistrationNumber() : null)
                .driverName(shipment.getTruck() != null ? shipment.getTruck().getOwner().getName() : null)
                .driverPhone(shipment.getTruck() != null ? shipment.getTruck().getOwner().getPhone() : null)
                .pickupPartnerId(shipment.getPickupPartner() != null ? shipment.getPickupPartner().getId() : null)
                .pickupPartnerName(shipment.getPickupPartner() != null ? shipment.getPickupPartner().getName() : null)
                .pickupAddress(shipment.getPickupAddress())
                .pickupCity(shipment.getPickupCity())
                .pickupPincode(shipment.getPickupPincode())
                .dropAddress(shipment.getDropAddress())
                .dropCity(shipment.getDropCity())
                .dropPincode(shipment.getDropPincode())
                .pickupLat(shipment.getPickupLat())
                .pickupLng(shipment.getPickupLng())
                .dropLat(shipment.getDropLat())
                .dropLng(shipment.getDropLng())
                .distanceKm(shipment.getDistanceKm())
                .totalWeightKg(shipment.getTotalWeightKg())
                .estimatedCost(shipment.getEstimatedCost())
                .gstCharge(shipment.getGstCharge())
                .driverPayout(shipment.getDriverPayout())
                .pickupPayout(shipment.getPickupPayout())
                .platformProfit(shipment.getPlatformProfit())
                .status(shipment.getStatus())
                .paymentStatus(shipment.getPaymentStatus())
                .paymentMode(shipment.getPaymentMode())
                .razorpayOrderId(shipment.getRazorpayOrderId())
                .razorpayKey(razorpayKeyId)
                .scheduledPickupTime(shipment.getScheduledPickupTime())
                .actualPickupTime(shipment.getActualPickupTime())
                .actualDeliveryTime(shipment.getActualDeliveryTime())
                .cancellationReason(shipment.getCancellationReason())
                .items(itemDTOs)
                .createdAt(shipment.getCreatedAt())
                .updatedAt(shipment.getUpdatedAt())
                .build();
        return response;
    }

    public com.logistics.platform.dto.response.EstimateResponse calculateEstimate(com.logistics.platform.dto.request.EstimateRequest request) {
        BigDecimal totalWeight = BigDecimal.ZERO;
        if (request.getItems() != null) {
            totalWeight = request.getItems().stream()
                    .map(item -> item.getWeightKg().multiply(BigDecimal.valueOf(item.getQuantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        if (totalWeight.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Total cargo weight must be greater than 0");
        }

        String pickup = request.getPickupCity() != null ? request.getPickupCity().trim().toLowerCase() : "";
        String drop = request.getDropCity() != null ? request.getDropCity().trim().toLowerCase() : "";

        BigDecimal distance = BigDecimal.ZERO;
        if (distanceService != null
                && request.getPickupPincode() != null && !request.getPickupPincode().isBlank()
                && request.getDropPincode() != null && !request.getDropPincode().isBlank()) {
            distance = distanceService.calculateDistanceKm(request.getPickupPincode(), request.getDropPincode())
                    .orElse(BigDecimal.ZERO);
        }

        if (distance.compareTo(BigDecimal.ZERO) == 0 && !pickup.isEmpty() && !drop.isEmpty()) {
            if (pickup.equals(drop)) {
                distance = BigDecimal.valueOf(15.0);
            } else {
                java.util.Map<String, Double> routes = new java.util.HashMap<>();
                routes.put("mumbai-delhi", 1415.0); routes.put("delhi-mumbai", 1415.0);
                routes.put("bangalore-mumbai", 980.0); routes.put("mumbai-bangalore", 980.0);
                routes.put("bangalore-delhi", 2150.0); routes.put("delhi-bangalore", 2150.0);
                routes.put("chennai-bangalore", 350.0); routes.put("bangalore-chennai", 350.0);
                routes.put("hyderabad-bangalore", 570.0); routes.put("bangalore-hyderabad", 570.0);

                String key = pickup + "-" + drop;
                if (routes.containsKey(key)) {
                    distance = BigDecimal.valueOf(routes.get(key));
                } else {
                    int pseudoRandom = (pickup.length() + drop.length()) * 47;
                    distance = BigDecimal.valueOf(200.0 + (pseudoRandom % 1000));
                }
            }
        }

        // Prefer DB-backed PricingEngineService (Admin-editable RateCards) whenever available
        if (pricingEngineService != null) {
            String srcPin = resolvePincode(request.getPickupPincode(), pickup, "400001");
            String dstPin = resolvePincode(request.getDropPincode(), drop, pickup.equals(drop) ? srcPin : "110001");

            PricingCalculateRequest pricingReq = new PricingCalculateRequest();
            pricingReq.setPickupPincode(srcPin);
            pricingReq.setDeliveryPincode(dstPin);
            pricingReq.setActualWeight(totalWeight);
            pricingReq.setPaymentMode("COD".equalsIgnoreCase(request.getPaymentMode()) ? "COD" : "PREPAID");
            pricingReq.setCodAmount(request.getCodAmount() != null ? request.getCodAmount() : BigDecimal.ZERO);

            PricingCalculateResponse pricingRes = pricingEngineService.calculatePricing(pricingReq);
            if (pricingRes != null && pricingRes.getCourierOptions() != null && !pricingRes.getCourierOptions().isEmpty()) {
                CourierOption chosen = pricingRes.getCourierOptions().stream()
                        .filter(o -> request.getCourierId() == null || request.getCourierId().equals(o.getCourierId()))
                        .findFirst()
                        .orElse(pricingRes.getCourierOptions().get(0));

                return com.logistics.platform.dto.response.EstimateResponse.builder()
                        .distanceKm(distance)
                        .totalWeightKg(totalWeight)
                        .estimatedCost(chosen.getTotal())
                        .zone(pricingRes.getZone() != null ? pricingRes.getZone().name() : null)
                        .courierName(chosen.getCourierName())
                        .freight(chosen.getFreight())
                        .fuelCharge(chosen.getFuelCharge())
                        .codCharge(chosen.getCodCharge())
                        .remoteCharge(chosen.getRemoteCharge())
                        .gstCharge(chosen.getGstCharge())
                        .build();
            }
        }

        // Fallback calculation only when no RateCard slabs match in DB or in isolated unit tests
        BigDecimal baseFare = BigDecimal.valueOf(90);
        double baseRatePerKg = 40.0;
        double weightDouble = totalWeight.doubleValue();
        if (weightDouble >= 200) baseRatePerKg = 8.0;
        else if (weightDouble >= 50) baseRatePerKg = 15.0;
        else if (weightDouble >= 10) baseRatePerKg = 25.0;

        double zoneMultiplier = 1.0;
        double distDouble = distance.doubleValue();
        if (distDouble < 50) zoneMultiplier = 0.4;
        else if (distDouble < 500) zoneMultiplier = 0.7;

        double finalRatePerKg = baseRatePerKg * zoneMultiplier;
        BigDecimal estimatedCost = baseFare.add(totalWeight.multiply(BigDecimal.valueOf(finalRatePerKg)));

        return com.logistics.platform.dto.response.EstimateResponse.builder()
                .distanceKm(distance)
                .totalWeightKg(totalWeight)
                .estimatedCost(estimatedCost)
                .build();
    }

    private String resolvePincode(String explicitPincode, String cityLower, String defaultFallback) {
        if (explicitPincode != null && !explicitPincode.isBlank()) {
            return explicitPincode.trim();
        }
        return switch (cityLower) {
            case "mumbai" -> "400001";
            case "delhi", "new delhi" -> "110001";
            case "bangalore", "bengaluru" -> "560001";
            case "chennai" -> "600001";
            case "hyderabad" -> "500001";
            case "kolkata" -> "700001";
            case "pune" -> "411001";
            case "ahmedabad" -> "380001";
            default -> defaultFallback;
        };
    }

    private void applyRevenueSplitSnapshot(Shipment shipment) {
        if (rateCardService == null || shipment.getEstimatedCost() == null) {
            return;
        }
        BigDecimal total = shipment.getEstimatedCost();
        BigDecimal gst = shipment.getGstCharge() != null ? shipment.getGstCharge() : BigDecimal.ZERO;
        BigDecimal subTotal = total.subtract(gst).max(BigDecimal.ZERO);
        UUID driverId = (shipment.getTruck() != null && shipment.getTruck().getOwner() != null)
                ? shipment.getTruck().getOwner().getId()
                : null;
        UUID pickupId = shipment.getPickupPartner() != null ? shipment.getPickupPartner().getId() : null;
        RateCardService.RevenueSplit split = rateCardService.calculateShipmentSplit(
                subTotal, gst, driverId, pickupId, shipment.getPickupPartner() != null
        );
        shipment.setDriverPayout(split.driverPayout());
        shipment.setPickupPayout(split.pickupPayout());
        shipment.setPlatformProfit(split.platformProfit());
    }

    private ShipmentEventPayload.ShipmentEventPayloadBuilder baseEvent(
            String eventType,
            Shipment shipment,
            UUID actorUserId,
            String ipAddress
    ) {
        User customer = shipment.getCustomer();
        Truck truck = shipment.getTruck();
        User driver = truck != null ? truck.getOwner() : null;
        User partner = shipment.getPickupPartner();

        return ShipmentEventPayload.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(eventType)
                .shipmentId(shipment.getId())
                .trackingNumber(shipment.getTrackingNumber())
                .customerId(customer != null ? customer.getId() : null)
                .customerEmail(customer != null ? customer.getEmail() : null)
                .customerName(customer != null ? customer.getName() : null)
                .customerPhone(customer != null ? customer.getPhone() : null)
                .driverId(driver != null ? driver.getId() : null)
                .driverEmail(driver != null ? driver.getEmail() : null)
                .driverName(driver != null ? driver.getName() : null)
                .driverPhone(driver != null ? driver.getPhone() : null)
                .pickupPartnerId(partner != null ? partner.getId() : null)
                .pickupPartnerEmail(partner != null ? partner.getEmail() : null)
                .pickupPartnerName(partner != null ? partner.getName() : null)
                .truckRegistrationNumber(truck != null ? truck.getRegistrationNumber() : null)
                .pickupAddress(shipment.getPickupAddress())
                .pickupCity(shipment.getPickupCity())
                .dropAddress(shipment.getDropAddress())
                .dropCity(shipment.getDropCity())
                .totalWeightKg(shipment.getTotalWeightKg())
                .estimatedCost(shipment.getEstimatedCost())
                .paymentMode(shipment.getPaymentMode())
                .actualPickupTime(shipment.getActualPickupTime())
                .actualDeliveryTime(shipment.getActualDeliveryTime())
                .cancellationReason(shipment.getCancellationReason())
                .actorUserId(actorUserId)
                .ipAddress(ipAddress)
                .occurredAt(Instant.now());
    }

    private void sendPaymentNotification(Shipment shipment, boolean success, String paymentId) {
        String subject = success
                ? "Payment Receipt for Shipment " + shipment.getTrackingNumber()
                : "Payment Failed for Shipment " + shipment.getTrackingNumber();

        String body = "Hello " + shipment.getCustomer().getName() + ",\n\n"
                + (success
                    ? "Your payment of INR " + shipment.getEstimatedCost() + " was verified successfully.\n"
                      + "Payment ID: " + paymentId + "\n"
                    : "Your payment verification failed for shipment " + shipment.getTrackingNumber() + ". Please retry payment from your dashboard.\n")
                + "Tracking Number: " + shipment.getTrackingNumber() + "\n\n"
                + "Best regards,\nEasyRoute Billing Team";

        notificationService.sendEmail(shipment.getCustomer().getEmail(), subject, body);
    }
}
