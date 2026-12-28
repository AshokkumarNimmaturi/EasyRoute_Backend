package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.AdminService;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.RateCardService;

import com.logistics.platform.dto.response.AdminDashboardSummary;
import com.logistics.platform.dto.response.AuditLogResponse;
import com.logistics.platform.dto.response.UserProfileResponse;
import com.logistics.platform.entity.*;
import com.logistics.platform.exception.BadRequestException;
import com.logistics.platform.exception.ResourceNotFoundException;
import com.logistics.platform.repository.AuditLogRepository;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminServiceImpl implements AdminService {

    private final UserRepository userRepository;
    private final TruckRepository truckRepository;
    private final ShipmentRepository shipmentRepository;
    private final AuditLogRepository AuditLogRepository;
    private final AuditLogService AuditLogService;
    private final NotificationService notificationService;
    private final RateCardService rateCardService;

    @Transactional
    public UserProfileResponse suspendUser(UUID userId, boolean suspend, String reason, User admin, String ipAddress) {
        if (userId.equals(admin.getId())) {
            throw new BadRequestException("You cannot suspend your own account");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        user.setActive(!suspend);
        User saved = userRepository.save(user);

        // Audit Log
        String action = suspend ? "SUSPEND_USER" : "REINSTATE_USER";
        AuditLogService.logAction(admin, action, "USER", userId, reason, ipAddress);

        // Send Email Notification (dispatched after commit)
        notificationService.sendTemplateEmail(
                saved.getEmail(),
                suspend ? "Important: Your EasyRoute Account Has Been Suspended" : "Your EasyRoute Account is Active Again!",
                suspend ? "user_suspended" : "user_reinstated",
                Map.of("reason", reason != null ? reason : "Violation of terms")
        );

        return mapToUserResponse(saved);
    }

    public void sendManualNotification(com.logistics.platform.dto.request.ForceNotificationRequest request) {
        if ("ALL".equalsIgnoreCase(request.getTarget())) {
            List<User> allUsers = userRepository.findAll();
            for (User u : allUsers) {
                if (u.getEmail() != null) {
                    notificationService.sendEmail(u.getEmail(), request.getSubject(), request.getMessage());
                }
            }
        } else if ("INDIVIDUAL".equalsIgnoreCase(request.getTarget())) {
            if (request.getUserId() == null) {
                throw new BadRequestException("User ID is required for INDIVIDUAL notifications");
            }
            User u = userRepository.findById(request.getUserId())
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
            notificationService.sendEmail(u.getEmail(), request.getSubject(), request.getMessage());
        } else {
            throw new BadRequestException("Invalid target type");
        }
    }

    public List<UserProfileResponse> getAllUsers(Role role, String search) {
        // Simple filter logic in-memory for basic phase, can be optimized with JPA specifications
        return userRepository.findAll().stream()
                .filter(u -> role == null || u.getRole() == role)
                .filter(u -> search == null
                        || u.getName().toLowerCase().contains(search.toLowerCase())
                        || u.getEmail().toLowerCase().contains(search.toLowerCase())
                        || (u.getUserCode() != null && u.getUserCode().toLowerCase().contains(search.toLowerCase())))
                .map(this::mapToUserResponse)
                .collect(Collectors.toList());
    }

    public AdminDashboardSummary getDashboardSummary() {
        long totalShipments = shipmentRepository.count();
        long pendingShipments = shipmentRepository.findByStatus(ShipmentStatus.PENDING).size();
        long activeShipments = shipmentRepository.findByStatusIn(
                List.of(ShipmentStatus.ASSIGNED, ShipmentStatus.PICKED, ShipmentStatus.IN_TRANSIT)
        ).size();
        long completedShipments = shipmentRepository.findByStatus(ShipmentStatus.DELIVERED).size();
        long cancelledShipments = shipmentRepository.findByStatus(ShipmentStatus.CANCELLED).size();

        long totalUsers = userRepository.count();
        long totalDrivers = userRepository.findAll().stream().filter(u -> u.getRole() == Role.ROLE_DRIVER).count();
        long totalCustomers = userRepository.findAll().stream().filter(u -> u.getRole() == Role.ROLE_CUSTOMER).count();

        long pendingTrucks = truckRepository.findByIsVerifiedFalseAndIsRejectedFalse().size();
        long activeTrucks = truckRepository.findByIsVerifiedTrueAndIsAvailableTrue().size();

        List<Shipment> deliveredShipments = shipmentRepository.findByStatus(ShipmentStatus.DELIVERED);
        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalGst = BigDecimal.ZERO;
        BigDecimal driverPayouts = BigDecimal.ZERO;
        BigDecimal pickupPayouts = BigDecimal.ZERO;
        BigDecimal platformProfit = BigDecimal.ZERO;

        for (Shipment s : deliveredShipments) {
            totalRevenue = totalRevenue.add(s.getEstimatedCost() != null ? s.getEstimatedCost() : BigDecimal.ZERO);
            RateCardService.RevenueSplit split = rateCardService.resolveSplitForShipment(s);
            totalGst = totalGst.add(split.gstAmount());
            driverPayouts = driverPayouts.add(split.driverPayout());
            pickupPayouts = pickupPayouts.add(split.pickupPayout());
            platformProfit = platformProfit.add(split.platformProfit());
        }

        BigDecimal totalPayouts = driverPayouts.add(pickupPayouts);

        return AdminDashboardSummary.builder()
                .totalShipments(totalShipments)
                .pendingShipments(pendingShipments)
                .activeShipments(activeShipments)
                .completedShipments(completedShipments)
                .cancelledShipments(cancelledShipments)
                .totalUsers(totalUsers)
                .totalDrivers(totalDrivers)
                .totalCustomers(totalCustomers)
                .pendingTrucks(pendingTrucks)
                .activeTrucks(activeTrucks)
                .totalRevenue(totalRevenue.setScale(2, java.math.RoundingMode.HALF_UP))
                .totalGst(totalGst.setScale(2, java.math.RoundingMode.HALF_UP))
                .driverPayouts(driverPayouts.setScale(2, java.math.RoundingMode.HALF_UP))
                .pickupPayouts(pickupPayouts.setScale(2, java.math.RoundingMode.HALF_UP))
                .totalPayouts(totalPayouts.setScale(2, java.math.RoundingMode.HALF_UP))
                .platformProfit(platformProfit.setScale(2, java.math.RoundingMode.HALF_UP))
                .build();
    }

    public List<AuditLogResponse> getAuditLogs() {
        return AuditLogRepository.findAll().stream()
                .map(log -> AuditLogResponse.builder()
                        .id(log.getId())
                        .userId(log.getUser().getId())
                        .userEmail(log.getUser().getEmail())
                        .action(log.getAction())
                        .entityType(log.getEntityType())
                        .entityId(log.getEntityId())
                        .notes(log.getNotes())
                        .ipAddress(log.getIpAddress())
                        .createdAt(log.getCreatedAt())
                        .build())
                .collect(Collectors.toList());
    }

    private UserProfileResponse mapToUserResponse(User user) {
        return UserProfileResponse.builder()
                .id(user.getId())
                .userCode(user.getUserCode())
                .name(user.getName())
                .email(user.getEmail())
                .phone(user.getPhone())
                .role(user.getRole())
                .isActive(user.isActive())
                .emailVerified(user.isEmailVerified())
                .profilePhotoUrl(user.getProfilePhotoUrl())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }
}

