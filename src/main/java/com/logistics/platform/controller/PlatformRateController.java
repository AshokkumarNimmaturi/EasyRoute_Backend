package com.logistics.platform.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.logistics.platform.dto.ApiResponse;
import com.logistics.platform.dto.request.RateCardRequest;
import com.logistics.platform.dto.response.PayoutSummaryResponse;
import com.logistics.platform.dto.response.RateCardResponse;
import com.logistics.platform.entity.Courier;
import com.logistics.platform.entity.User;
import com.logistics.platform.entity.UserRateCard;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.RateCardService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/rates")
@RequiredArgsConstructor
public class PlatformRateController {

    private final RateCardService rateCardService;
    private final AuditLogService auditLogService;

    // Admin can see all global role revenue split rates
    @GetMapping("/global")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<UserRateCard>> getGlobalRates() {
        return ResponseEntity.ok(rateCardService.getAllGlobalRates());
    }

    // Admin can update a role revenue split rate card
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserRateCard> updateRateCard(
            @PathVariable("id") UUID id,
            @RequestBody UserRateCard updatedRate,
            Authentication authentication,
            HttpServletRequest httpRequest) {
        updatedRate.setId(id);
        UserRateCard saved = rateCardService.saveRateCard(updatedRate);
        if (authentication != null && authentication.getPrincipal() instanceof User admin) {
            auditLogService.logAction(
                    admin,
                    "UPDATE_USER_RATE_CARD",
                    "USER_RATE_CARD",
                    saved.getId(),
                    "Updated role rate card: " + saved.getName(),
                    httpRequest.getRemoteAddr()
            );
        }
        return ResponseEntity.ok(saved);
    }

    // Admin can list all couriers
    @GetMapping("/couriers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<Courier>>> getAllCouriers() {
        return ResponseEntity.ok(ApiResponse.success("Couriers fetched", rateCardService.getAllCouriers()));
    }

    // Admin can list all shipping rate cards (Zone x Weight slabs)
    @GetMapping("/shipping-cards")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<RateCardResponse>>> getAllShippingRateCards() {
        return ResponseEntity.ok(ApiResponse.success("Shipping rate cards fetched", rateCardService.getAllShippingRateCards()));
    }

    // Admin can create a new shipping rate card
    @PostMapping("/shipping-cards")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<RateCardResponse>> createShippingRateCard(
            @Valid @RequestBody RateCardRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest) {
        RateCardResponse created = rateCardService.createShippingRateCard(request);
        if (authentication != null && authentication.getPrincipal() instanceof User admin) {
            auditLogService.logAction(
                    admin,
                    "CREATE_SHIPPING_RATE_CARD",
                    "RATE_CARD",
                    created.getId(),
                    "Created rate card for " + created.getCourierName() + " [" + created.getZoneType() + "]",
                    httpRequest.getRemoteAddr()
            );
        }
        return ResponseEntity.ok(ApiResponse.success("Shipping rate card created", created));
    }

    // Admin can update an existing shipping rate card
    @PutMapping("/shipping-cards/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<RateCardResponse>> updateShippingRateCard(
            @PathVariable("id") UUID id,
            @Valid @RequestBody RateCardRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest) {
        RateCardResponse updated = rateCardService.updateShippingRateCard(id, request);
        if (authentication != null && authentication.getPrincipal() instanceof User admin) {
            auditLogService.logAction(
                    admin,
                    "UPDATE_SHIPPING_RATE_CARD",
                    "RATE_CARD",
                    updated.getId(),
                    "Updated rate card for " + updated.getCourierName() + " [" + updated.getZoneType() + "]",
                    httpRequest.getRemoteAddr()
            );
        }
        return ResponseEntity.ok(ApiResponse.success("Shipping rate card updated", updated));
    }

    // Any authenticated user can see their own effective rate
    @GetMapping("/my-rate")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserRateCard> getMyRate(Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        UserRateCard rate = rateCardService.getEffectiveRateForUser(user.getId(), user.getRole());
        return ResponseEntity.ok(rate);
    }

    // Backend-calculated payout & earnings summary for Drivers and Pickup Partners
    @GetMapping("/payout-summary")
    @PreAuthorize("hasAnyRole('DRIVER', 'PICKUP')")
    public ResponseEntity<ApiResponse<PayoutSummaryResponse>> getMyPayoutSummary(Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(ApiResponse.success(
                "Payout summary calculated",
                rateCardService.getPayoutSummaryForUser(user)
        ));
    }
}
