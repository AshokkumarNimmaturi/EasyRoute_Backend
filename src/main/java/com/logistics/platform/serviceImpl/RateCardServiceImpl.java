package com.logistics.platform.serviceImpl;

import com.logistics.platform.dto.request.RateCardRequest;
import com.logistics.platform.dto.response.PayoutSummaryResponse;
import com.logistics.platform.dto.response.RateCardResponse;
import com.logistics.platform.entity.Courier;
import com.logistics.platform.entity.RateCard;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.entity.User;
import com.logistics.platform.entity.UserRateCard;
import com.logistics.platform.exception.ResourceNotFoundException;
import com.logistics.platform.repository.CourierRepository;
import com.logistics.platform.repository.RateCardRepository;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.repository.UserRateCardRepository;
import com.logistics.platform.service.RateCardService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RateCardServiceImpl implements RateCardService {

    private final UserRateCardRepository userRateCardRepository;
    private final RateCardRepository rateCardRepository;
    private final CourierRepository courierRepository;
    private final ShipmentRepository shipmentRepository;

    @Cacheable(value = "globalRateCards")
    public List<UserRateCard> getAllGlobalRates() {
        return userRateCardRepository.findByUserIdIsNullAndActiveTrue();
    }

    public UserRateCard getEffectiveRateForUser(UUID userId, Role role) {
        if (userId != null) {
            Optional<UserRateCard> override = userRateCardRepository.findByUserIdAndActiveTrue(userId);
            if (override.isPresent()) {
                return override.get();
            }
        }
        List<UserRateCard> globalRates = userRateCardRepository.findByTargetRoleAndActiveTrue(role);
        return globalRates.isEmpty() ? null : globalRates.get(0);
    }

    @Transactional
    @CacheEvict(value = "globalRateCards", allEntries = true)
    public UserRateCard saveRateCard(UserRateCard incoming) {
        if (incoming.getId() != null) {
            UserRateCard existing = userRateCardRepository.findById(incoming.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Rate card not found with id: " + incoming.getId()));
            if (incoming.getName() != null) {
                existing.setName(incoming.getName());
            }
            existing.setBaseFare(incoming.getBaseFare());
            existing.setCommissionPercentage(incoming.getCommissionPercentage());
            existing.setFixedFee(incoming.getFixedFee());
            existing.setActive(incoming.isActive());
            return userRateCardRepository.save(existing);
        }
        return userRateCardRepository.save(incoming);
    }

    public List<Courier> getAllCouriers() {
        return courierRepository.findAll();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "shippingRateCards")
    public List<RateCardResponse> getAllShippingRateCards() {
        return new ArrayList<>(rateCardRepository.findAll().stream()
                .map(RateCardResponse::from)
                .toList());
    }

    @Transactional
    @CacheEvict(value = "shippingRateCards", allEntries = true)
    public RateCardResponse createShippingRateCard(RateCardRequest request) {
        Courier courier = courierRepository.findById(request.getCourierId())
                .orElseThrow(() -> new ResourceNotFoundException("Courier not found with id: " + request.getCourierId()));

        RateCard card = RateCard.builder()
                .courier(courier)
                .zoneType(request.getZoneType())
                .weightFrom(request.getWeightFrom())
                .weightTo(request.getWeightTo())
                .basePrice(request.getBasePrice())
                .additionalWeightPrice(request.getAdditionalWeightPrice())
                .codFixedFee(orZero(request.getCodFixedFee()))
                .codPercentage(orZero(request.getCodPercentage()))
                .fuelPercentage(orZero(request.getFuelPercentage()))
                .gstPercentage(request.getGstPercentage() != null ? request.getGstPercentage() : BigDecimal.valueOf(18))
                .remoteAreaCharge(orZero(request.getRemoteAreaCharge()))
                .rtoPercentage(orZero(request.getRtoPercentage()))
                .active(request.isActive())
                .build();

        return RateCardResponse.from(rateCardRepository.save(card));
    }

    @Transactional
    @CacheEvict(value = "shippingRateCards", allEntries = true)
    public RateCardResponse updateShippingRateCard(UUID id, RateCardRequest request) {
        RateCard existing = rateCardRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Shipping rate card not found with id: " + id));
        Courier courier = courierRepository.findById(request.getCourierId())
                .orElseThrow(() -> new ResourceNotFoundException("Courier not found with id: " + request.getCourierId()));

        existing.setCourier(courier);
        existing.setZoneType(request.getZoneType());
        existing.setWeightFrom(request.getWeightFrom());
        existing.setWeightTo(request.getWeightTo());
        existing.setBasePrice(request.getBasePrice());
        existing.setAdditionalWeightPrice(request.getAdditionalWeightPrice());
        existing.setCodFixedFee(orZero(request.getCodFixedFee()));
        existing.setCodPercentage(orZero(request.getCodPercentage()));
        existing.setFuelPercentage(orZero(request.getFuelPercentage()));
        existing.setGstPercentage(request.getGstPercentage() != null ? request.getGstPercentage() : BigDecimal.valueOf(18));
        existing.setRemoteAreaCharge(orZero(request.getRemoteAreaCharge()));
        existing.setRtoPercentage(orZero(request.getRtoPercentage()));
        existing.setActive(request.isActive());

        return RateCardResponse.from(rateCardRepository.save(existing));
    }

    @Override
    public RevenueSplit calculateShipmentSplit(
            BigDecimal preGstSubTotal,
            BigDecimal gstAmount,
            UUID driverUserId,
            UUID pickupUserId,
            boolean hasPickupPartner
    ) {
        BigDecimal subTotal = orZero(preGstSubTotal).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal gst = orZero(gstAmount).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        UserRateCard adminCard = getEffectiveRateForUser(null, Role.ROLE_ADMIN);
        UserRateCard driverCard = getEffectiveRateForUser(driverUserId, Role.ROLE_DRIVER);
        UserRateCard pickupCard = getEffectiveRateForUser(pickupUserId, Role.ROLE_PICKUP);

        BigDecimal adminPct = adminCard != null && adminCard.getCommissionPercentage() != null
                ? adminCard.getCommissionPercentage()
                : BigDecimal.ZERO;

        BigDecimal minAdminMargin = subTotal.multiply(adminPct)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .min(subTotal);
        BigDecimal payoutPool = subTotal.subtract(minAdminMargin).max(BigDecimal.ZERO);

        BigDecimal pickupPayout = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (hasPickupPartner && pickupCard != null) {
            BigDecimal pickupFixed = orZero(pickupCard.getFixedFee());
            BigDecimal pickupComm = pickupCard.getCommissionPercentage() != null
                    ? subTotal.multiply(pickupCard.getCommissionPercentage())
                            .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            pickupPayout = pickupFixed.add(pickupComm).setScale(2, RoundingMode.HALF_UP).min(payoutPool);
        }

        BigDecimal remainingPool = payoutPool.subtract(pickupPayout).max(BigDecimal.ZERO);

        BigDecimal driverPayout = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (driverCard != null) {
            BigDecimal driverBase = orZero(driverCard.getBaseFare());
            BigDecimal driverComm = driverCard.getCommissionPercentage() != null
                    ? subTotal.multiply(driverCard.getCommissionPercentage())
                            .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            driverPayout = driverBase.add(driverComm).setScale(2, RoundingMode.HALF_UP).min(remainingPool);
        }

        BigDecimal platformProfit = subTotal.subtract(driverPayout).subtract(pickupPayout)
                .setScale(2, RoundingMode.HALF_UP);

        return new RevenueSplit(subTotal, gst, driverPayout, pickupPayout, platformProfit);
    }

    @Override
    public RevenueSplit resolveSplitForShipment(Shipment job) {
        BigDecimal total = orZero(job.getEstimatedCost());
        BigDecimal gst = orZero(job.getGstCharge());
        BigDecimal subTotal = total.subtract(gst).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        if (job.getDriverPayout() != null && job.getPickupPayout() != null && job.getPlatformProfit() != null) {
            return new RevenueSplit(
                    subTotal,
                    gst.setScale(2, RoundingMode.HALF_UP),
                    job.getDriverPayout().setScale(2, RoundingMode.HALF_UP),
                    job.getPickupPayout().setScale(2, RoundingMode.HALF_UP),
                    job.getPlatformProfit().setScale(2, RoundingMode.HALF_UP)
            );
        }

        UUID driverId = (job.getTruck() != null && job.getTruck().getOwner() != null)
                ? job.getTruck().getOwner().getId()
                : null;
        UUID pickupId = job.getPickupPartner() != null ? job.getPickupPartner().getId() : null;
        return calculateShipmentSplit(subTotal, gst, driverId, pickupId, job.getPickupPartner() != null);
    }

    @Transactional(readOnly = true)
    public PayoutSummaryResponse getPayoutSummaryForUser(User user) {
        UserRateCard adminCard = getEffectiveRateForUser(null, Role.ROLE_ADMIN);
        UserRateCard driverCard = getEffectiveRateForUser(
                user.getRole() == Role.ROLE_DRIVER ? user.getId() : null, Role.ROLE_DRIVER);
        UserRateCard pickupCard = getEffectiveRateForUser(
                user.getRole() == Role.ROLE_PICKUP ? user.getId() : null, Role.ROLE_PICKUP);

        BigDecimal platformFeePct = adminCard != null && adminCard.getCommissionPercentage() != null
                ? adminCard.getCommissionPercentage()
                : BigDecimal.ZERO;
        BigDecimal driverBaseFare = driverCard != null && driverCard.getBaseFare() != null
                ? driverCard.getBaseFare()
                : BigDecimal.ZERO;
        BigDecimal driverCommPct = driverCard != null && driverCard.getCommissionPercentage() != null
                ? driverCard.getCommissionPercentage()
                : BigDecimal.ZERO;
        BigDecimal pickupFixedFee = pickupCard != null && pickupCard.getFixedFee() != null
                ? pickupCard.getFixedFee()
                : BigDecimal.ZERO;

        List<Shipment> jobs = (user.getRole() == Role.ROLE_PICKUP)
                ? shipmentRepository.findByPickupPartner(user)
                : shipmentRepository.findByTruck_Owner(user);

        LocalDate today = LocalDate.now();
        YearMonth thisMonth = YearMonth.now();

        BigDecimal grossTotal = BigDecimal.ZERO;
        BigDecimal feeTotal = BigDecimal.ZERO;
        BigDecimal netTotal = BigDecimal.ZERO;
        BigDecimal todayTotal = BigDecimal.ZERO;
        BigDecimal monthTotal = BigDecimal.ZERO;
        BigDecimal pendingTotal = BigDecimal.ZERO;
        int completed = 0;
        int inProgress = 0;
        List<PayoutSummaryResponse.JobPayoutItem> breakdown = new ArrayList<>();

        for (Shipment job : jobs) {
            RevenueSplit split = resolveSplitForShipment(job);
            if (job.getStatus() == ShipmentStatus.DELIVERED) {
                completed++;
                BigDecimal gross = split.preGstSubTotal();
                BigDecimal fee = split.platformProfit();
                BigDecimal net = (user.getRole() == Role.ROLE_PICKUP)
                        ? split.pickupPayout()
                        : split.driverPayout();

                grossTotal = grossTotal.add(gross);
                feeTotal = feeTotal.add(fee);
                netTotal = netTotal.add(net);

                LocalDate completedDate = (job.getActualDeliveryTime() != null
                        ? job.getActualDeliveryTime()
                        : job.getUpdatedAt() != null ? job.getUpdatedAt() : job.getCreatedAt()).toLocalDate();
                if (completedDate.equals(today)) {
                    todayTotal = todayTotal.add(net);
                }
                if (YearMonth.from(completedDate).equals(thisMonth)) {
                    monthTotal = monthTotal.add(net);
                }

                breakdown.add(PayoutSummaryResponse.JobPayoutItem.builder()
                        .shipmentId(job.getId())
                        .trackingNumber(job.getTrackingNumber())
                        .pickupCity(job.getPickupCity())
                        .dropCity(job.getDropCity())
                        .totalWeightKg(job.getTotalWeightKg())
                        .grossAmount(gross)
                        .platformFee(fee)
                        .netEarning(net)
                        .build());
            } else if (job.getStatus() == ShipmentStatus.ASSIGNED
                    || job.getStatus() == ShipmentStatus.PICKED
                    || job.getStatus() == ShipmentStatus.IN_TRANSIT) {
                inProgress++;
                pendingTotal = pendingTotal.add(
                        user.getRole() == Role.ROLE_PICKUP ? split.pickupPayout() : split.driverPayout()
                );
            }
        }

        return PayoutSummaryResponse.builder()
                .grossEarnings(grossTotal.setScale(2, RoundingMode.HALF_UP))
                .platformFee(feeTotal.setScale(2, RoundingMode.HALF_UP))
                .netEarnings(netTotal.setScale(2, RoundingMode.HALF_UP))
                .pendingPayout(pendingTotal.setScale(2, RoundingMode.HALF_UP))
                .todayEarnings(todayTotal.setScale(2, RoundingMode.HALF_UP))
                .thisMonthEarnings(monthTotal.setScale(2, RoundingMode.HALF_UP))
                .platformCommissionPercentage(platformFeePct)
                .driverBaseFare(driverBaseFare)
                .driverCommissionPercentage(driverCommPct)
                .pickupFixedFee(pickupFixedFee)
                .completedJobs(completed)
                .inProgressJobs(inProgress)
                .jobBreakdown(breakdown)
                .build();
    }

    private BigDecimal orZero(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }
}
