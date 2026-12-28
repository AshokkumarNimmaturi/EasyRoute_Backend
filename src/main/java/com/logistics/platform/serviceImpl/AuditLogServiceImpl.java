package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.entity.AuditLog;
import com.logistics.platform.entity.User;
import com.logistics.platform.repository.AuditLogRepository;
import com.logistics.platform.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logAction(User user, String action, String entityType, UUID entityId, String notes, String ipAddress) {
        AuditLog log = AuditLog.builder()
                .user(user)
                .action(action)
                .entityType(entityType)
                .entityId(entityId)
                .notes(notes)
                .ipAddress(ipAddress)
                .build();
        auditLogRepository.save(log);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logAction(UUID userId, String action, String entityType, UUID entityId, String notes, String ipAddress) {
        if (userId == null) {
            return;
        }
        User userRef = userRepository.getReferenceById(userId);
        logAction(userRef, action, entityType, entityId, notes, ipAddress);
    }
}


