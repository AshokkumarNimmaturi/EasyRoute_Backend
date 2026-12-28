package com.logistics.platform.service;

import com.logistics.platform.dto.request.ForceNotificationRequest;
import com.logistics.platform.dto.response.AdminDashboardSummary;
import com.logistics.platform.dto.response.AuditLogResponse;
import com.logistics.platform.dto.response.UserProfileResponse;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.User;

import java.util.List;
import java.util.UUID;

public interface AdminService {

    UserProfileResponse suspendUser(UUID userId, boolean suspend, String reason, User admin, String ipAddress);

    void sendManualNotification(ForceNotificationRequest request);

    List<UserProfileResponse> getAllUsers(Role role, String search);

    AdminDashboardSummary getDashboardSummary();

    List<AuditLogResponse> getAuditLogs();
}
