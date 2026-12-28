package com.logistics.platform.service;

import com.logistics.platform.dto.request.PricingCalculateRequest;
import com.logistics.platform.dto.response.PricingCalculateResponse;

public interface PricingEngineService {

    PricingCalculateResponse calculatePricing(PricingCalculateRequest request);
}
