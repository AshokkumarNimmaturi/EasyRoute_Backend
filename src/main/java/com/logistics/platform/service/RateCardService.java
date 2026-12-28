package com.logistics.platform.service;

import com.logistics.platform.dto.request.RateCardRequest;
import com.logistics.platform.dto.response.PayoutSummaryResponse;
import com.logistics.platform.dto.response.RateCardResponse;
import com.logistics.platform.entity.Courier;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.Shipment;
import com.logistics.platform.entity.User;
import com.logistics.platform.entity.UserRateCard;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface RateCardService {

    record RevenueSplit(
            BigDecimal preGstSubTotal,
            BigDecimal gstAmount,
            BigDecimal driverPayout,
            BigDecimal pickupPayout,
            BigDecimal platformProfit
    ) {}

    List<UserRateCard> getAllGlobalRates();

    UserRateCard getEffectiveRateForUser(UUID userId, Role role);

    UserRateCard saveRateCard(UserRateCard rateCard);

    List<Courier> getAllCouriers();

    List<RateCardResponse> getAllShippingRateCards();

    RateCardResponse createShippingRateCard(RateCardRequest request);

    RateCardResponse updateShippingRateCard(UUID id, RateCardRequest request);

    RevenueSplit calculateShipmentSplit(
            BigDecimal preGstSubTotal,
            BigDecimal gstAmount,
            UUID driverUserId,
            UUID pickupUserId,
            boolean hasPickupPartner
    );

    RevenueSplit resolveSplitForShipment(Shipment shipment);

    PayoutSummaryResponse getPayoutSummaryForUser(User user);
}
