package com.logistics.platform.service;

import com.logistics.platform.entity.AppVersion;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface AppVersionService {

    AppVersion createVersion(AppVersion appVersion);

    List<AppVersion> getAllVersions();

    AppVersion updateVersionStatus(UUID id, String status);

    List<AppVersion> getActiveVersionsByPlatform(String platform);

    Map<String, Object> checkClientVersion(String platform, String versionNumber);
}
