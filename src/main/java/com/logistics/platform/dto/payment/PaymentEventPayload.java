package com.logistics.platform.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentEventPayload {
    private String eventId;
    private String eventType;
    private String shipmentId;
    private String orderId;
    private String paymentId;
    private BigDecimal amount;
    private String currency;
    private String customerEmail;
    private String status;
    private String message;
    private Instant occurredAt;
}
