package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.plan.MealPlanResponse;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.dto.user.UserDataExportResponse;
import com.dietoptimizer.dto.user.UserDataExportResponse.AccountInfo;
import com.dietoptimizer.model.MealPlan;
import com.dietoptimizer.model.User;
import com.dietoptimizer.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class UserAccountService {

    private final UserRepository userRepository;
    private final NutritionProfileRepository profileRepository;
    private final PantryItemRepository pantryItemRepository;
    private final MealPlanRepository mealPlanRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailVerificationCodeRepository verificationCodeRepository;
    private final ProfileService profileService;
    private final PantryService pantryService;
    private final MealPlanService mealPlanService;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public void deleteMyAccount(Long userId, String currentPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Невірний поточний пароль");
        }

        // Explicitly delete all owned entities in dependency order (zero orphans)
        List<MealPlan> plans = mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (!plans.isEmpty()) {
            mealPlanRepository.deleteAll(plans);
            mealPlanRepository.flush();
        }

        pantryItemRepository.deleteByUserId(userId);
        profileRepository.findByUserId(userId).ifPresent(profileRepository::delete);
        refreshTokenRepository.deleteByUserId(userId);
        verificationCodeRepository.deleteByUserId(userId);
        userRepository.delete(user);
        userRepository.flush();
    }

    @Transactional(readOnly = true)
    public UserDataExportResponse exportMyData(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        AccountInfo accountInfo = new AccountInfo(
                user.getId(),
                user.getEmail(),
                user.getRole(),
                Boolean.TRUE.equals(user.getEmailVerified()),
                user.getCreatedAt()
        );

        ProfileResponse profile = profileRepository.findByUserId(userId)
                .map(ignored -> profileService.getProfile(userId))
                .orElse(null);

        List<PantryItemResponse> pantryItems = pantryService.getPantry(userId);
        List<MealPlanResponse> mealPlans = mealPlanService.getAllPlansForExport(userId);

        return new UserDataExportResponse(
                Instant.now(),
                accountInfo,
                profile,
                pantryItems,
                mealPlans
        );
    }
}
