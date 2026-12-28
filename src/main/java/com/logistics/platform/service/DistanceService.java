package com.logistics.platform.service;

import com.logistics.platform.entity.PincodeLocation;

import java.math.BigDecimal;
import java.util.Optional;

public interface DistanceService {

    Optional<PincodeLocation> resolvePincode(String pincode);

    Optional<BigDecimal> calculateDistanceKm(String pickupPincode, String dropPincode);
}
