package com.logistics.platform.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

@Data
public class ForceNotificationRequest {

    @NotBlank(message = "Target is required (ALL or INDIVIDUAL)")
    private String target; // "ALL" or "INDIVIDUAL"

    private UUID userId; // Optional, required if target is INDIVIDUAL

    @NotBlank(message = "Subject is required")
    private String subject;

    @NotBlank(message = "Message is required")
    private String message;
}
