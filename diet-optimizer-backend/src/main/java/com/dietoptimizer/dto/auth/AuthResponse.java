package com.dietoptimizer.dto.auth;

import com.dietoptimizer.model.User;
import com.dietoptimizer.model.enums.Role;

public record AuthResponse(
        String accessToken,
        String token,
        String refreshToken,
        Long userId,
        String email,
        Role role,
        boolean hasPassword,
        UserSummary user
) {
    public record UserSummary(
            Long id,
            String email,
            Role role,
            boolean emailVerified,
            boolean hasPassword
    ) {}

    public static AuthResponse of(String accessToken, String refreshToken, User user) {
        boolean hasPassword = user.hasPassword();
        return new AuthResponse(
                accessToken,
                accessToken,
                refreshToken,
                user.getId(),
                user.getEmail(),
                user.getRole(),
                hasPassword,
                new UserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.getRole(),
                        Boolean.TRUE.equals(user.getEmailVerified()),
                        hasPassword
                )
        );
    }
}
