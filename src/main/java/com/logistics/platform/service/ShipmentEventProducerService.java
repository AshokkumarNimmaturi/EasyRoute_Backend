package com.logistics.platform.service;

import com.logistics.platform.dto.ShipmentEventPayload;

public interface ShipmentEventProducerService {

    void publish(ShipmentEventPayload event);
}
