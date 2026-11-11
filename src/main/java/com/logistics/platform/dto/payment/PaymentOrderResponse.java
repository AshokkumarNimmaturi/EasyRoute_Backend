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
public class PaymentOrderResponse {
    private boolean success;
    private String orderId;
    private BigDecimal amount;
    private String currency;
    private String razorpayKeyId;
    private String status;
    private String message;
    private String idempotencyKey;
}

