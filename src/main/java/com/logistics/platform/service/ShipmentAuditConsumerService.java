package com.logistics.platform.service;

public interface ShipmentAuditConsumerService {

    void consumeShipmentEventForAudit(String rawMessage);
}
