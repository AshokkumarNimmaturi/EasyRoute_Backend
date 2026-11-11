package com.logistics.platform.client;

import com.logistics.platform.dto.payment.PaymentOrderRequest;
import com.logistics.platform.dto.payment.PaymentOrderResponse;
import com.logistics.platform.dto.payment.PaymentVerifyDto;
import com.logistics.platform.dto.payment.PaymentVerifyResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Declarative Feign Client for PAYMENT-SERVICE.
 * Resolves instances dynamically via Eureka and load-balances across all active instances.
 */
@FeignClient(name = "PAYMENT-SERVICE")
public interface PaymentFeignClient {

    @PostMapping("/api/v1/payments/create-order")
    ResponseEntity<PaymentOrderResponse> createOrder(@RequestBody PaymentOrderRequest request);

    @PostMapping("/api/v1/payments/verify")
    ResponseEntity<PaymentVerifyResponse> verifyPayment(@RequestBody PaymentVerifyDto request);
}

