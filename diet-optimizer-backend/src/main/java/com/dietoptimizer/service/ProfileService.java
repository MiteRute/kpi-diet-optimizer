package com.dietoptimizer.service;

import com.dietoptimizer.dto.profile.ProfileRequest;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.model.NutritionProfile;
import com.dietoptimizer.model.User;
import com.dietoptimizer.repository.NutritionProfileRepository;
import com.dietoptimizer.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final BigDecimal MIN_WEEKLY_BUDGET_UAH = new BigDecimal("100.00");
    private static final BigDecimal MAX_WEEKLY_BUDGET_UAH = new BigDecimal("50000.00");

    private final NutritionProfileRepository profileRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(Long userId) {
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Профіль харчування не знайдено"));
        return toResponse(profile);
    }

    @Transactional
    public ProfileResponse updateProfile(Long userId, ProfileRequest request) {
        validateMacroBounds(request);

        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseGet(() -> {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
                    NutritionProfile p = new NutritionProfile();
                    p.setUser(user);
                    return p;
                });

        profile.setTargetCalories(request.targetCalories());
        profile.setMinProtein(request.minProtein());
        profile.setMaxProtein(request.maxProtein());
        profile.setMinFat(request.minFat());
        profile.setMaxFat(request.maxFat());
        profile.setMinCarbs(request.minCarbs());
        profile.setMaxCarbs(request.maxCarbs());
        profile.setMaxWeeklyBudgetUah(request.maxWeeklyBudgetUah());
        profile.setMaxCookTimeMin(request.maxCookTimeMin());
        profile.setMealsPerDay(request.mealsPerDay());
        profile.setAllowedPrepTypes(request.allowedPrepTypes());
        profile.setExcludedProductIds(request.excludedProductIds());
        profile.setPriorityCost(request.priorityCost() != null ? request.priorityCost() : 3);
        profile.setPriorityMacros(request.priorityMacros() != null ? request.priorityMacros() : 3);
        profile.setPriorityTime(request.priorityTime() != null ? request.priorityTime() : 3);
        profile.setPriorityVariety(request.priorityVariety() != null ? request.priorityVariety() : 3);

        NutritionProfile saved = profileRepository.save(profile);
        return toResponse(saved);
    }

    private void validateMacroBounds(ProfileRequest req) {
        if (req.maxWeeklyBudgetUah() == null
                || req.maxWeeklyBudgetUah().compareTo(MIN_WEEKLY_BUDGET_UAH) < 0
                || req.maxWeeklyBudgetUah().compareTo(MAX_WEEKLY_BUDGET_UAH) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Тижневий бюджет має бути від 100 до 50 000 ₴");
        }
        if (req.minProtein() > req.maxProtein()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Мінімум білків не може перевищувати максимум");
        }
        if (req.minFat() > req.maxFat()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Мінімум жирів не може перевищувати максимум");
        }
        if (req.minCarbs() > req.maxCarbs()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Мінімум вуглеводів не може перевищувати максимум");
        }
    }

    private ProfileResponse toResponse(NutritionProfile p) {
        return new ProfileResponse(
                p.getId(),
                p.getUser().getId(),
                p.getTargetCalories(),
                p.getMinProtein(),
                p.getMaxProtein(),
                p.getMinFat(),
                p.getMaxFat(),
                p.getMinCarbs(),
                p.getMaxCarbs(),
                p.getMaxWeeklyBudgetUah(),
                p.getMaxCookTimeMin(),
                p.getMealsPerDay(),
                p.getAllowedPrepTypes(),
                p.getExcludedProductIds(),
                p.getPriorityCost(),
                p.getPriorityMacros(),
                p.getPriorityTime(),
                p.getPriorityVariety()
        );
    }
}
