package com.logistics.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.client.PaymentFeignClient;
import com.logistics.platform.client.PaymentOrderResult;
import com.logistics.platform.client.PaymentServiceClient;
import com.logistics.platform.repository.ShipmentRepository;
import com.logistics.platform.security.TokenBlacklistService;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.serviceImpl.PaymentEventConsumerServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReliabilityAndRedisTests {

    @Mock
    private PaymentFeignClient paymentFeignClient;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private NotificationService notificationService;

    @Test
    void paymentClientFallbackReturns503ResultOnDownstreamFailure() {
        PaymentServiceClient client = new PaymentServiceClient(paymentFeignClient);

        PaymentOrderResult result = client.createPaymentOrderFallback(
                UUID.randomUUID(), BigDecimal.valueOf(500), "cust@example.com", "idemp_1",
                new RuntimeException("Connection refused")
        );
        assertFalse(result.isSuccess());
        assertEquals(503, result.getHttpStatusCode());
        assertFalse(client.verifyPaymentFallback(
                UUID.randomUUID().toString(), "ord_1", "pay_1", "sig_1",
                new RuntimeException("Timeout")
        ));
    }

    @Test
    void tokenBlacklistStoresAndChecksTokensAndFailsOpenWhenRedisDown() {
        TokenBlacklistService service = new TokenBlacklistService();
        assertFalse(service.isTokenRevoked("sample.jwt.token"));

        ReflectionTestUtils.setField(service, "redisTemplate", redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        service.revokeToken("sample.jwt.token", 60000L);
        verify(valueOperations).set(anyString(), eq("revoked"), eq(Duration.ofMillis(60000L)));

        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        assertTrue(service.isTokenRevoked("sample.jwt.token"));

        when(redisTemplate.hasKey(anyString())).thenThrow(new RuntimeException("Redis down"));
        assertFalse(service.isTokenRevoked("sample.jwt.token"));
    }

    @Test
    void malformedKafkaPayloadThrowsIllegalArgumentExceptionForDltRouting() {
        PaymentEventConsumerServiceImpl consumer = new PaymentEventConsumerServiceImpl(
                shipmentRepository, auditLogService, notificationService, new ObjectMapper()
        );
        assertThrows(IllegalArgumentException.class, () -> consumer.consumePaymentEvent("{bad-json"));
    }
}
