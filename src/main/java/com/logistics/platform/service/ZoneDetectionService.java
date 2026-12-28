package com.logistics.platform.service;

import com.logistics.platform.entity.ZoneType;

public interface ZoneDetectionService {

    ZoneType detectZone(String sourcePincode, String destinationPincode);
}
