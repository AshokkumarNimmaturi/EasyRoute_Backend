package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.CourierRecommendationService;
import com.logistics.platform.service.PricingEngineService;
import com.logistics.platform.service.RateCardService;
import com.logistics.platform.service.ZoneDetectionService;

import com.logistics.platform.dto.request.PricingCalculateRequest;
import com.logistics.platform.dto.response.CourierOption;
import com.logistics.platform.dto.response.PricingCalculateResponse;
import com.logistics.platform.entity.*;
import com.logistics.platform.repository.CourierRepository;
import com.logistics.platform.repository.RateCardRepository;
import com.logistics.platform.repository.SellerContractRepository;
import com.logistics.platform.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PricingEngineServiceImpl implements PricingEngineService {

    private final ZoneDetectionService zoneDetectionService;
    private final CourierRecommendationService courierRecommendationService;
    private final CourierRepository courierRepository;
    private final RateCardRepository rateCardRepository;
    private final SellerContractRepository sellerContractRepository;
    private final UserRepository userRepository;
    private final RateCardService rateCardService;

    @Transactional(readOnly = true)
    public PricingCalculateResponse calculatePricing(PricingCalculateRequest request) {
        // Step 1: Calculate volumetric weight
        // Formula: (length * breadth * height) / 5000
        BigDecimal length = request.getLength() != null ? request.getLength() : BigDecimal.ZERO;
        BigDecimal breadth = request.getBreadth() != null ? request.getBreadth() : BigDecimal.ZERO;
        BigDecimal height = request.getHeight() != null ? request.getHeight() : BigDecimal.ZERO;
        BigDecimal volume = length.multiply(breadth).multiply(height);
        BigDecimal volumetricWeight = volume.divide(BigDecimal.valueOf(5000), 3, RoundingMode.HALF_UP);

        // Step 2: Calculate chargeable weight
        BigDecimal chargeableWeight = request.getActualWeight().max(volumetricWeight);

        // Step 3: Detect shipping zone
        ZoneType zone = zoneDetectionService.detectZone(request.getPickupPincode(), request.getDeliveryPincode());

        // Setup Seller Contract context if provided
        User seller = null;
        if (request.getSellerEmail() != null && !request.getSellerEmail().isEmpty()) {
            seller = userRepository.findByEmail(request.getSellerEmail()).orElse(null);
        }

        // Step 4: Fetch active Rate Cards for the detected Zone (fallback to NATIONAL if zone has no specific slabs)
        List<RateCard> rateCards = rateCardRepository.findByZoneTypeAndActiveTrue(zone);
        if (rateCards.isEmpty() && zone != ZoneType.NATIONAL) {
            rateCards = rateCardRepository.findByZoneTypeAndActiveTrue(ZoneType.NATIONAL);
        }
        List<CourierOption> options = new ArrayList<>();
        List<Courier> activeCouriers = courierRepository.findByActiveTrueOrderByPriorityAsc();
        
        // Fetch Platform Revenue Split Configurations
        UserRateCard adminRate = rateCardService.getEffectiveRateForUser(null, Role.ROLE_ADMIN);
        UserRateCard driverRate = rateCardService.getEffectiveRateForUser(null, Role.ROLE_DRIVER);
        UserRateCard pickupRate = rateCardService.getEffectiveRateForUser(null, Role.ROLE_PICKUP);

        for (RateCard card : rateCards) {
            // Check weight slab
            if (chargeableWeight.compareTo(card.getWeightFrom()) >= 0 &&
                chargeableWeight.compareTo(card.getWeightTo()) <= 0) {

                Courier courier = card.getCourier();

                // Step 5: Calculate Freight (basePrice for first kg in slab + additionalWeightPrice per extra kg)
                BigDecimal freight = card.getBasePrice();
                if (card.getAdditionalWeightPrice() != null
                        && card.getAdditionalWeightPrice().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal extraUnits = chargeableWeight.subtract(card.getWeightFrom())
                            .setScale(0, RoundingMode.CEILING)
                            .subtract(BigDecimal.ONE)
                            .max(BigDecimal.ZERO);
                    freight = freight.add(extraUnits.multiply(card.getAdditionalWeightPrice()));
                }

                // Step 6: COD Charges
                BigDecimal codCharge = BigDecimal.ZERO;
                if ("COD".equalsIgnoreCase(request.getPaymentMode())) {
                    BigDecimal codAmt = request.getCodAmount() != null ? request.getCodAmount() : BigDecimal.ZERO;
                    BigDecimal percentageFee = codAmt
                            .multiply(card.getCodPercentage() != null ? card.getCodPercentage().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
                    BigDecimal fixedFee = card.getCodFixedFee() != null ? card.getCodFixedFee() : BigDecimal.ZERO;
                    codCharge = percentageFee.max(fixedFee);
                }

                // Step 7: Fuel Surcharge
                BigDecimal fuelCharge = BigDecimal.ZERO;
                if (card.getFuelPercentage() != null) {
                    fuelCharge = freight.multiply(card.getFuelPercentage().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
                }

                // Step 8: Remote Surcharge
                BigDecimal remoteCharge = BigDecimal.ZERO;
                if (zone == ZoneType.REMOTE && card.getRemoteAreaCharge() != null) {
                    remoteCharge = card.getRemoteAreaCharge();
                }

                // Apply Seller Contract Discount if applicable
                if (seller != null) {
                    Optional<SellerContract> contractOpt = sellerContractRepository.findBySellerAndCourierId(seller, courier.getId());
                    if (contractOpt.isPresent()) {
                        SellerContract contract = contractOpt.get();
                        if (contract.getDiscountPercentage() != null) {
                            BigDecimal discount = freight.multiply(contract.getDiscountPercentage().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
                            freight = freight.subtract(discount);
                        }
                    }
                }

                // Step 9: GST
                BigDecimal subTotal = freight.add(codCharge).add(fuelCharge).add(remoteCharge);
                BigDecimal gstCharge = BigDecimal.ZERO;
                if (card.getGstPercentage() != null) {
                    gstCharge = subTotal.multiply(card.getGstPercentage().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
                }

                // Step 10: Final Total
                BigDecimal total = subTotal.add(gstCharge);

                // Step 11: Reconciled Pre-GST Revenue Split (guarantees platform profit >= min admin margin and payouts <= subTotal)
                RateCardService.RevenueSplit split = rateCardService.calculateShipmentSplit(
                        subTotal, gstCharge, null, null, true
                );

                options.add(CourierOption.builder()
                        .courierId(courier.getId())
                        .courierName(courier.getName())
                        .freight(freight.setScale(2, RoundingMode.HALF_UP))
                        .codCharge(codCharge.setScale(2, RoundingMode.HALF_UP))
                        .fuelCharge(fuelCharge.setScale(2, RoundingMode.HALF_UP))
                        .gstCharge(gstCharge.setScale(2, RoundingMode.HALF_UP))
                        .remoteCharge(remoteCharge.setScale(2, RoundingMode.HALF_UP))
                        .total(total.setScale(2, RoundingMode.HALF_UP))
                        .driverPayout(split.driverPayout())
                        .pickupPayout(split.pickupPayout())
                        .adminMargin(split.platformProfit())
                        .etaDays(courier.getAvgDeliveryDays() != null ? courier.getAvgDeliveryDays() : 3)
                        .build());
            }
        }

        // Apply Recommendation Engine to filter to top 3
        List<CourierOption> topOptions = courierRecommendationService.recommendCouriers(options, activeCouriers);

        return PricingCalculateResponse.builder()
                .zone(zone)
                .volumetricWeight(volumetricWeight)
                .chargeableWeight(chargeableWeight)
                .courierOptions(topOptions)
                .build();
    }
}
