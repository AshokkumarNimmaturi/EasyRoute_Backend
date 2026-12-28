package com.logistics.platform.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayoutSummaryResponse {
    private BigDecimal grossEarnings;
    private BigDecimal platformFee;
    private BigDecimal netEarnings;
    private BigDecimal pendingPayout;
    private BigDecimal todayEarnings;
    private BigDecimal thisMonthEarnings;

    private BigDecimal platformCommissionPercentage;
    private BigDecimal driverBaseFare;
    private BigDecimal driverCommissionPercentage;
    private BigDecimal pickupFixedFee;

    private int completedJobs;
    private int inProgressJobs;
    private List<JobPayoutItem> jobBreakdown;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JobPayoutItem {
        private UUID shipmentId;
        private String trackingNumber;
        private String pickupCity;
        private String dropCity;
        private BigDecimal totalWeightKg;
        private BigDecimal grossAmount;
        private BigDecimal platformFee;
        private BigDecimal netEarning;
    }
}
