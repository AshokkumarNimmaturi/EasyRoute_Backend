package com.logistics.platform.dto.request;

import lombok.Data;
import java.math.BigDecimal;
import java.util.List;
import com.logistics.platform.dto.ShipmentItemDTO;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EstimateRequest {
    private String pickupCity;
    private String dropCity;
    private String pickupPincode;
    private String dropPincode;
    private String paymentMode;
    private BigDecimal codAmount;
    private java.util.UUID courierId;
    private List<ShipmentItemDTO> items;
}
