package com.logistics.platform.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentOrderResult {
    private boolean success;
    private int httpStatusCode;
    private String rawResponseBody;
    private String orderId;
    private String razorpayKeyId;
    private String errorMessage;
    private boolean fallbackActive;

    public static PaymentOrderResult success(int statusCode, String rawBody, String orderId, String razorpayKeyId) {
        return PaymentOrderResult.builder()
                .success(true)
                .httpStatusCode(statusCode)
                .rawResponseBody(rawBody)
                .orderId(orderId)
                .razorpayKeyId(razorpayKeyId)
                .fallbackActive(false)
                .build();
    }

    public static PaymentOrderResult fallback(int statusCode, String rawBody, String errorMessage) {
        return PaymentOrderResult.builder()
                .success(false)
                .httpStatusCode(statusCode)
                .rawResponseBody(rawBody)
                .errorMessage(errorMessage)
                .fallbackActive(true)
                .build();
    }
}

