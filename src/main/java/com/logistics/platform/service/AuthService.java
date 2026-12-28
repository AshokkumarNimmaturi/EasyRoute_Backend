package com.logistics.platform.service;

import com.logistics.platform.dto.request.LoginRequest;
import com.logistics.platform.dto.request.ProfileUpdateRequest;
import com.logistics.platform.dto.request.RegisterRequest;
import com.logistics.platform.dto.response.AuthResponse;
import com.logistics.platform.dto.response.UserProfileResponse;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request, String ipAddress);

    UserProfileResponse getProfile(String email);

    UserProfileResponse updateProfile(String email, ProfileUpdateRequest request, String ipAddress);
}
