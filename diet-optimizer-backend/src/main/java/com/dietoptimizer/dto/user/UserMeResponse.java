package com.dietoptimizer.dto.user;

import com.dietoptimizer.model.enums.Role;

public record UserMeResponse(
        Long id,
        String email,
        Role role,
        boolean emailVerified,
        boolean hasPassword
) {}
