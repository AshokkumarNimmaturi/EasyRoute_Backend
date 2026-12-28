package com.logistics.platform.service;

public interface PaymentEventConsumerService {

    void consumePaymentEvent(String rawMessage);
}
