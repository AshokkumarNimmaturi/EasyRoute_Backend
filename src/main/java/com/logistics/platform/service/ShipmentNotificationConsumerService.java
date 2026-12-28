package com.logistics.platform.service;

public interface ShipmentNotificationConsumerService {

    void consumeShipmentEventForNotification(String rawMessage);
}
