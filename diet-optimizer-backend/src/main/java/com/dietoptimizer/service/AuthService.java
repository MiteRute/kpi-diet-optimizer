package com.dietoptimizer.service;

import com.dietoptimizer.dto.auth.AuthResponse;
import com.dietoptimizer.dto.auth.LoginRequest;
import com.dietoptimizer.dto.auth.RegisterRequest;
import com.dietoptimizer.model.NutritionProfile;
import com.dietoptimizer.model.User;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.Role;
import com.dietoptimizer.repository.NutritionProfileRepository;
import com.dietoptimizer.repository.UserRepository;
import com.dietoptimizer.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final NutritionProfileRepository profileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Користувач із такою електронною поштою вже зареєстрований");
        }

        User user = User.builder()
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .role(Role.USER)
                .build();
        user = userRepository.save(user);

        // Initialize a sensible default nutrition profile for new users
        NutritionProfile defaultProfile = NutritionProfile.builder()
                .user(user)
                .targetCalories(2000)
                .minProtein(100)
                .maxProtein(160)
                .minFat(50)
                .maxFat(85)
                .minCarbs(170)
                .maxCarbs(270)
                .maxWeeklyBudgetUah(new BigDecimal("1800.00"))
                .maxCookTimeMin(30)
                .mealsPerDay(3)
                .priorityCost(3)
                .priorityMacros(3)
                .priorityTime(3)
                .priorityVariety(3)
                .build();
        defaultProfile.setAllowedPrepTypes(EnumSet.allOf(PrepType.class));
        profileRepository.save(defaultProfile);

        String token = jwtService.generateToken(user);
        return new AuthResponse(token, user.getId(), user.getEmail(), user.getRole());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Невірна електронна пошта або пароль"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Невірна електронна пошта або пароль");
        }

        String token = jwtService.generateToken(user);
        return new AuthResponse(token, user.getId(), user.getEmail(), user.getRole());
    }
}
