package com.logistics.platform.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.payment.PaymentOrderRequest;
import com.logistics.platform.dto.payment.PaymentOrderResponse;
import com.logistics.platform.dto.payment.PaymentVerifyDto;
import com.logistics.platform.dto.payment.PaymentVerifyResponse;
import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class PaymentServiceClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceClient.class);

    private final PaymentFeignClient paymentFeignClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public PaymentServiceClient(PaymentFeignClient paymentFeignClient) {
        this.paymentFeignClient = paymentFeignClient;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Calls PAYMENT-SERVICE via Eureka-discovered, load-balanced OpenFeign.
     */
    public PaymentOrderResult createPaymentOrder(UUID shipmentId, BigDecimal amount, String customerEmail, String idempotencyKey) {
        PaymentOrderRequest request = PaymentOrderRequest.builder()
                .shipmentId(shipmentId != null ? shipmentId.toString() : null)
                .amount(amount)
                .currency("INR")
                .customerEmail(customerEmail)
                .idempotencyKey(idempotencyKey)
                .build();

        log.info("================================================================================");
        log.info("[FEIGN REQUEST] -> Calling PAYMENT-SERVICE (Eureka Load-Balanced)");
        log.info("Request: {}", request);
        log.info("================================================================================");

        try {
            ResponseEntity<PaymentOrderResponse> response = paymentFeignClient.createOrder(request);
            int statusCode = response.getStatusCode().value();
            PaymentOrderResponse body = response.getBody();
            String rawJson = objectMapper.writeValueAsString(body);

            log.info("================================================================================");
            log.info("[FEIGN RESPONSE] <- Received from PAYMENT-SERVICE");
            log.info("Status Code: {} {}", statusCode, response.getStatusCode());
            log.info("Response Body: {}", rawJson);
            log.info("================================================================================");

            if (body != null && body.isSuccess()) {
                return PaymentOrderResult.success(statusCode, rawJson, body.getOrderId(), body.getRazorpayKeyId());
            } else {
                return PaymentOrderResult.fallback(statusCode, rawJson, body != null ? body.getMessage() : "Payment order creation failed");
            }

        } catch (FeignException ex) {
            int statusCode = ex.status() > 0 ? ex.status() : 503;
            String responseBody = ex.contentUTF8();
            if (responseBody == null || responseBody.isBlank()) {
                responseBody = "{\"status\": " + statusCode + ", \"message\": \"" + ex.getMessage() + "\"}";
            }

            log.error("================================================================================");
            log.error("[FEIGN DOWNSTREAM FAILURE] <- PAYMENT-SERVICE returned status: {}", statusCode);
            log.error("Error: {}", ex.getMessage());
            log.error("================================================================================");

            return PaymentOrderResult.fallback(statusCode, responseBody, "Payment Service is unavailable (HTTP " + statusCode + ")");
        } catch (Exception ex) {
            log.error("[UNEXPECTED ERROR] Feign call failed: {}", ex.getMessage(), ex);
            String fallbackJson = "{\"status\": 503, \"error\": \"Client Exception\", \"message\": \"" + ex.getMessage() + "\"}";
            return PaymentOrderResult.fallback(503, fallbackJson, ex.getMessage());
        }
    }

    /**
     * Delegates payment verification to PAYMENT-SERVICE via OpenFeign.
     */
    public boolean verifyPayment(String shipmentId, String razorpayOrderId, String razorpayPaymentId, String razorpaySignature) {
        PaymentVerifyDto payload = PaymentVerifyDto.builder()
                .shipmentId(shipmentId)
                .razorpayOrderId(razorpayOrderId)
                .razorpayPaymentId(razorpayPaymentId)
                .razorpaySignature(razorpaySignature)
                .build();

        log.info("[FEIGN REQUEST] -> Verifying Payment via PAYMENT-SERVICE");

        try {
            ResponseEntity<PaymentVerifyResponse> response = paymentFeignClient.verifyPayment(payload);
            PaymentVerifyResponse body = response.getBody();
            log.info("[FEIGN RESPONSE] <- Status: {}, Body: {}", response.getStatusCode(), body);
            return body != null && body.isVerified();
        } catch (Exception e) {
            log.error("[FEIGN VERIFY FAILED] Payment Service verification call failed: {}", e.getMessage());
            return false;
        }
    }
}
