package com.logistics.platform.service;

import com.logistics.platform.entity.User;

import java.util.UUID;

public interface AuditLogService {

    void logAction(User user, String action, String entityType, UUID entityId, String notes, String ipAddress);

    void logAction(UUID userId, String action, String entityType, UUID entityId, String notes, String ipAddress);
}
