package com.logistics.platform.service;

import com.logistics.platform.dto.request.AssignmentRequest;
import com.logistics.platform.dto.request.BulkAssignmentRequest;
import com.logistics.platform.dto.request.EstimateRequest;
import com.logistics.platform.dto.request.PaymentVerifyRequest;
import com.logistics.platform.dto.request.ShipmentCreateRequest;
import com.logistics.platform.dto.request.ShipmentStatusUpdateRequest;
import com.logistics.platform.dto.response.EstimateResponse;
import com.logistics.platform.dto.response.ShipmentResponse;
import com.logistics.platform.entity.ShipmentStatus;
import com.logistics.platform.entity.User;

import java.util.List;
import java.util.UUID;

public interface ShipmentService {

    ShipmentResponse bookShipment(ShipmentCreateRequest request, String customerEmail);

    void verifyPayment(UUID shipmentId, PaymentVerifyRequest request);

    List<ShipmentResponse> getMyShipments(String email, ShipmentStatus status);

    ShipmentResponse getShipmentDetail(UUID id, String email);

    ShipmentResponse assignTruck(UUID shipmentId, AssignmentRequest request, User admin, String ipAddress);

    List<ShipmentResponse> bulkAssign(BulkAssignmentRequest request, User admin, String ipAddress);

    ShipmentResponse updateStatus(UUID shipmentId, ShipmentStatusUpdateRequest request, User user, String ipAddress);

    List<ShipmentResponse> getUnassignedShipments();

    List<ShipmentResponse> findConsolidationCandidates(UUID shipmentId);

    ShipmentResponse assignPickupPartner(UUID shipmentId, UUID partnerId);

    EstimateResponse calculateEstimate(EstimateRequest request);
}
