package com.logistics.platform.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentVerifyDto {
    private String shipmentId;
    private String razorpayOrderId;
    private String razorpayPaymentId;
    private String razorpaySignature;
}

