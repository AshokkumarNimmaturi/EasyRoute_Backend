package com.logistics.platform.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentOrderRequest {
    private String shipmentId;
    private BigDecimal amount;
    private String currency;
    private String customerEmail;
    private String idempotencyKey;
}

