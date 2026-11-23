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
        UserSummary user
) {
    public record UserSummary(
            Long id,
            String email,
            Role role,
            boolean emailVerified
    ) {}

    public static AuthResponse of(String accessToken, String refreshToken, User user) {
        return new AuthResponse(
                accessToken,
                accessToken,
                refreshToken,
                user.getId(),
                user.getEmail(),
                user.getRole(),
                new UserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.getRole(),
                        Boolean.TRUE.equals(user.getEmailVerified())
                )
        );
    }
}
