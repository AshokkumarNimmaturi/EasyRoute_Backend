package com.logistics.platform.dto.request;

import com.logistics.platform.entity.ZoneType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class RateCardRequest {

    @NotNull(message = "Courier ID is required")
    private UUID courierId;

    @NotNull(message = "Zone type is required")
    private ZoneType zoneType;

    @NotNull
    @DecimalMin("0.0")
    private BigDecimal weightFrom;

    @NotNull
    @DecimalMin("0.0")
    private BigDecimal weightTo;

    @NotNull
    @DecimalMin("0.0")
    private BigDecimal basePrice;

    @NotNull
    @DecimalMin("0.0")
    private BigDecimal additionalWeightPrice;

    private BigDecimal codFixedFee = BigDecimal.ZERO;
    private BigDecimal codPercentage = BigDecimal.ZERO;
    private BigDecimal fuelPercentage = BigDecimal.ZERO;
    private BigDecimal gstPercentage = BigDecimal.valueOf(18);
    private BigDecimal remoteAreaCharge = BigDecimal.ZERO;
    private BigDecimal rtoPercentage = BigDecimal.ZERO;
    private boolean active = true;
}
