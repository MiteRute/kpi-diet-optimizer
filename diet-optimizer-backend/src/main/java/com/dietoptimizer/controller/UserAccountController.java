package com.dietoptimizer.controller;

import com.dietoptimizer.dto.user.DeleteAccountRequest;
import com.dietoptimizer.dto.user.UserDataExportResponse;
import com.dietoptimizer.dto.user.UserMeResponse;
import com.dietoptimizer.security.UserPrincipal;
import com.dietoptimizer.service.UserAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "User Account & Privacy")
public class UserAccountController {

    private final UserAccountService userAccountService;

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user's account metadata (including hasPassword)")
    public UserMeResponse getMe(@AuthenticationPrincipal UserPrincipal principal) {
        return userAccountService.getMe(principal.getId());
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Permanently delete current user account and all personal data after password or word confirmation")
    public void deleteMyAccount(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) DeleteAccountRequest request
    ) {
        userAccountService.deleteMyAccount(principal.getId(), request);
    }

    @GetMapping("/me/export")
    @Operation(summary = "Export all personal data for the current user as JSON (without passwordHash)")
    public UserDataExportResponse exportMyData(@AuthenticationPrincipal UserPrincipal principal) {
        return userAccountService.exportMyData(principal.getId());
    }
}
