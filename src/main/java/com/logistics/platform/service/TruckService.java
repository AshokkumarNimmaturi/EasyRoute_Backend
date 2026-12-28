package com.logistics.platform.service;

import com.logistics.platform.dto.request.TruckRegisterRequest;
import com.logistics.platform.dto.request.TruckUpdateRequest;
import com.logistics.platform.dto.response.TruckResponse;
import com.logistics.platform.entity.User;

import java.util.List;
import java.util.UUID;

public interface TruckService {

    TruckResponse registerTruck(TruckRegisterRequest request, String driverEmail);

    List<TruckResponse> getMyTrucks(String driverEmail);

    List<TruckResponse> getPendingTrucks();

    List<TruckResponse> getAllTrucks();

    TruckResponse getTruckById(UUID id);

    TruckResponse verifyTruck(UUID id, boolean verify, String notes, User admin, String ipAddress);

    TruckResponse toggleAvailability(UUID id, String driverEmail);

    TruckResponse updateTruck(UUID truckId, TruckUpdateRequest request, String userEmail);

    List<TruckResponse> getAvailablePickupPartners(String city);
}
