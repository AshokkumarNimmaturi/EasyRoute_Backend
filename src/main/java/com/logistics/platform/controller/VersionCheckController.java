package com.logistics.platform.controller;

import com.logistics.platform.service.AppVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/versions")
@RequiredArgsConstructor
public class VersionCheckController {

    private final AppVersionService appVersionService;

    @GetMapping("/check")
    public ResponseEntity<Map<String, Object>> checkVersion(
            @RequestParam String platform,
            @RequestParam String version) {
        return ResponseEntity.ok(appVersionService.checkClientVersion(platform, version));
    }
}
