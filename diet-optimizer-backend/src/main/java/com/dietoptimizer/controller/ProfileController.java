package com.dietoptimizer.controller;

import com.dietoptimizer.dto.profile.ProfileRequest;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.security.UserPrincipal;
import com.dietoptimizer.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
@Tag(name = "Nutrition Profile")
public class ProfileController {

    private final ProfileService profileService;

    @GetMapping
    @Operation(summary = "Get current user's nutrition profile")
    public ProfileResponse getProfile(@AuthenticationPrincipal UserPrincipal principal) {
        return profileService.getProfile(principal.getId());
    }

    @PutMapping
    @Operation(summary = "Update current user's nutrition profile")
    public ProfileResponse updateProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProfileRequest request
    ) {
        return profileService.updateProfile(principal.getId(), request);
    }
}
