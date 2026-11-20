package com.dietoptimizer.dto.auth;

import com.dietoptimizer.model.enums.Role;

public record AuthResponse(
        String token,
        Long userId,
        String email,
        Role role
) {}
