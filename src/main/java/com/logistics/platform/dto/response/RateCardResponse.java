package com.logistics.platform.dto.response;

import com.logistics.platform.entity.RateCard;
import com.logistics.platform.entity.ZoneType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateCardResponse {
    private UUID id;
    private UUID courierId;
    private String courierName;
    private ZoneType zoneType;
    private BigDecimal weightFrom;
    private BigDecimal weightTo;
    private BigDecimal basePrice;
    private BigDecimal additionalWeightPrice;
    private BigDecimal codFixedFee;
    private BigDecimal codPercentage;
    private BigDecimal fuelPercentage;
    private BigDecimal gstPercentage;
    private BigDecimal remoteAreaCharge;
    private BigDecimal rtoPercentage;
    private boolean active;

    public static RateCardResponse from(RateCard card) {
        return RateCardResponse.builder()
                .id(card.getId())
                .courierId(card.getCourier() != null ? card.getCourier().getId() : null)
                .courierName(card.getCourier() != null ? card.getCourier().getName() : null)
                .zoneType(card.getZoneType())
                .weightFrom(card.getWeightFrom())
                .weightTo(card.getWeightTo())
                .basePrice(card.getBasePrice())
                .additionalWeightPrice(card.getAdditionalWeightPrice())
                .codFixedFee(card.getCodFixedFee())
                .codPercentage(card.getCodPercentage())
                .fuelPercentage(card.getFuelPercentage())
                .gstPercentage(card.getGstPercentage())
                .remoteAreaCharge(card.getRemoteAreaCharge())
                .rtoPercentage(card.getRtoPercentage())
                .active(card.isActive())
                .build();
    }
}
