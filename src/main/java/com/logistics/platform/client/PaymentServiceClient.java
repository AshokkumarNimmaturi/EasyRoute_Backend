package com.logistics.platform.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.dto.payment.PaymentOrderRequest;
import com.logistics.platform.dto.payment.PaymentOrderResponse;
import com.logistics.platform.dto.payment.PaymentVerifyDto;
import com.logistics.platform.dto.payment.PaymentVerifyResponse;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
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
     * Calls PAYMENT-SERVICE via Eureka-discovered, load-balanced OpenFeign with Resilience4j circuit breaker.
     */
    @CircuitBreaker(name = "paymentService", fallbackMethod = "createPaymentOrderFallback")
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

        ResponseEntity<PaymentOrderResponse> response = paymentFeignClient.createOrder(request);
        int statusCode = response.getStatusCode().value();
        PaymentOrderResponse body = response.getBody();
        String rawJson = serializeQuietly(body);

        log.info("================================================================================");
        log.info("[FEIGN RESPONSE] <- Received from PAYMENT-SERVICE");
        log.info("Status Code: {} {}", statusCode, response.getStatusCode());
        log.info("Response Body: {}", rawJson);
        log.info("================================================================================");

        if (body != null && body.isSuccess()) {
            return PaymentOrderResult.success(statusCode, rawJson, body.getOrderId(), body.getRazorpayKeyId());
        }
        return PaymentOrderResult.fallback(statusCode, rawJson, body != null ? body.getMessage() : "Payment order creation failed");
    }

    public PaymentOrderResult createPaymentOrderFallback(
            UUID shipmentId, BigDecimal amount, String customerEmail, String idempotencyKey, Throwable ex) {
        if (ex instanceof FeignException feignEx) {
            int statusCode = feignEx.status() > 0 ? feignEx.status() : 503;
            String responseBody = feignEx.contentUTF8();
            if (responseBody == null || responseBody.isBlank()) {
                responseBody = "{\"status\": " + statusCode + ", \"message\": \"" + feignEx.getMessage() + "\"}";
            }
            log.error("[FEIGN DOWNSTREAM FAILURE] <- PAYMENT-SERVICE returned status: {} ({})", statusCode, feignEx.getMessage());
            return PaymentOrderResult.fallback(statusCode, responseBody, "Payment Service is unavailable (HTTP " + statusCode + ")");
        }
        log.error("[CIRCUIT BREAKER / FALLBACK] PAYMENT-SERVICE call failed: {}", ex.getMessage());
        String fallbackJson = "{\"status\": 503, \"error\": \"Service Unavailable\", \"message\": \"" + ex.getMessage() + "\"}";
        return PaymentOrderResult.fallback(503, fallbackJson, ex.getMessage());
    }

    private String serializeQuietly(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            return String.valueOf(body);
        }
    }

    /**
     * Delegates payment verification to PAYMENT-SERVICE via OpenFeign with Resilience4j circuit breaker.
     */
    @CircuitBreaker(name = "paymentService", fallbackMethod = "verifyPaymentFallback")
    public boolean verifyPayment(String shipmentId, String razorpayOrderId, String razorpayPaymentId, String razorpaySignature) {
        PaymentVerifyDto payload = PaymentVerifyDto.builder()
                .shipmentId(shipmentId)
                .razorpayOrderId(razorpayOrderId)
                .razorpayPaymentId(razorpayPaymentId)
                .razorpaySignature(razorpaySignature)
                .build();

        log.info("[FEIGN REQUEST] -> Verifying Payment via PAYMENT-SERVICE");

        ResponseEntity<PaymentVerifyResponse> response = paymentFeignClient.verifyPayment(payload);
        PaymentVerifyResponse body = response.getBody();
        log.info("[FEIGN RESPONSE] <- Status: {}, Body: {}", response.getStatusCode(), body);
        return body != null && body.isVerified();
    }

    public boolean verifyPaymentFallback(
            String shipmentId, String razorpayOrderId, String razorpayPaymentId, String razorpaySignature, Throwable ex) {
        log.error("[FEIGN VERIFY FALLBACK] Payment Service verification failed: {}", ex.getMessage());
        return false;
    }
}
