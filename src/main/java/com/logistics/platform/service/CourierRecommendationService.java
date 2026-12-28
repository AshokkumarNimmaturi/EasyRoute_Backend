package com.logistics.platform.service;

import com.logistics.platform.dto.response.CourierOption;
import com.logistics.platform.entity.Courier;

import java.util.List;

public interface CourierRecommendationService {

    List<CourierOption> recommendCouriers(List<CourierOption> options, List<Courier> couriers);
}
