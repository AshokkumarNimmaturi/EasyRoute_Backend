package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.AppVersionService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.logistics.platform.entity.AppVersion;
import com.logistics.platform.repository.AppVersionRepository;

import lombok.RequiredArgsConstructor;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AppVersionServiceImpl implements AppVersionService {

    private final AppVersionRepository appVersionRepository;

    public AppVersion createVersion(AppVersion appVersion) {
        return appVersionRepository.save(appVersion);
    }

    public List<AppVersion> getAllVersions() {
        return appVersionRepository.findAll();
    }

    public AppVersion updateVersionStatus(UUID id, String status) {
        AppVersion version = appVersionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("AppVersion not found"));
        version.setStatus(status);
        return appVersionRepository.save(version);
    }

    public List<AppVersion> getActiveVersionsByPlatform(String platform) {
        return appVersionRepository.findByPlatformAndStatus(platform, "ACTIVE");
    }

    @Override
    public Map<String, Object> checkClientVersion(String platform, String versionNumber) {
        String normalizedPlatform = platform == null ? "" : platform.trim().toUpperCase();
        String normalizedVersion = versionNumber == null ? "" : versionNumber.trim();

        Optional<AppVersion> registered = appVersionRepository
                .findFirstByPlatformAndVersionNumberIgnoreCase(normalizedPlatform, normalizedVersion);

        List<AppVersion> activeVersions = appVersionRepository
                .findByPlatformAndStatus(normalizedPlatform, "ACTIVE");
        String latestVersion = activeVersions.isEmpty()
                ? normalizedVersion
                : activeVersions.get(activeVersions.size() - 1).getVersionNumber();

        Map<String, Object> result = new HashMap<>();
        result.put("platform", normalizedPlatform);
        result.put("versionNumber", normalizedVersion);
        result.put("latestVersion", latestVersion);

        if (registered.isPresent()) {
            AppVersion match = registered.get();
            boolean deprecated = "DEPRECATED".equalsIgnoreCase(match.getStatus());
            boolean mandatory = Boolean.TRUE.equals(match.getIsMandatoryUpdate());
            result.put("registered", true);
            result.put("status", match.getStatus());
            result.put("apiVersion", match.getApiVersion());
            result.put("isMandatoryUpdate", mandatory);
            result.put("updateRequired", deprecated && mandatory);
        } else {
            result.put("registered", false);
            result.put("status", "ACTIVE");
            result.put("apiVersion", "V1");
            result.put("isMandatoryUpdate", false);
            result.put("updateRequired", false);
        }
        return result;
    }
}
