package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.plan.MealPlanResponse;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.dto.user.DeleteAccountRequest;
import com.dietoptimizer.dto.user.UserDataExportResponse;
import com.dietoptimizer.dto.user.UserDataExportResponse.AccountInfo;
import com.dietoptimizer.dto.user.UserMeResponse;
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

    public static final String DELETE_CONFIRMATION_WORD = "ВИДАЛИТИ";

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

    @Transactional(readOnly = true)
    public UserMeResponse getMe(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        return new UserMeResponse(
                user.getId(),
                user.getEmail(),
                user.getRole(),
                Boolean.TRUE.equals(user.getEmailVerified()),
                user.hasPassword()
        );
    }

    @Transactional
    public void deleteMyAccount(Long userId, DeleteAccountRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        if (user.hasPassword()) {
            String password = request != null ? request.password() : null;
            if (password == null || password.isBlank() || !passwordEncoder.matches(password, user.getPasswordHash())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Невірний поточний пароль");
            }
        } else {
            String confirmationText = request != null ? request.confirmationText() : null;
            if (confirmationText == null || !DELETE_CONFIRMATION_WORD.equalsIgnoreCase(confirmationText.trim())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Введіть слово ВИДАЛИТИ для підтвердження"
                );
            }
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
