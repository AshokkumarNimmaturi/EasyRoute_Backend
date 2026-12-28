package com.logistics.platform.service;

import com.logistics.platform.dto.request.RouteMappingRequest;
import com.logistics.platform.dto.response.RouteMappingResponse;

import java.util.List;

public interface RouteMappingService {

    RouteMappingResponse createOrUpdateRouteMapping(RouteMappingRequest request);

    List<RouteMappingResponse> getAllRouteMappings();

    List<RouteMappingResponse> getRouteMappingsByCities(String pickupCity, String dropCity);
}
