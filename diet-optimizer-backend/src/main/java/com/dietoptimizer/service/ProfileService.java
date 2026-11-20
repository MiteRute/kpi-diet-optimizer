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

@Service
@RequiredArgsConstructor
public class ProfileService {

    private final NutritionProfileRepository profileRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(Long userId) {
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Nutrition profile not found"));
        return toResponse(profile);
    }

    @Transactional
    public ProfileResponse updateProfile(Long userId, ProfileRequest request) {
        validateMacroBounds(request);

        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseGet(() -> {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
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
        profile.setPriorityCost(request.priorityCost());
        profile.setPriorityMacros(request.priorityMacros());
        profile.setPriorityTime(request.priorityTime());
        profile.setPriorityVariety(request.priorityVariety());

        NutritionProfile saved = profileRepository.save(profile);
        return toResponse(saved);
    }

    private void validateMacroBounds(ProfileRequest req) {
        if (req.minProtein() > req.maxProtein()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minProtein must be <= maxProtein");
        }
        if (req.minFat() > req.maxFat()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minFat must be <= maxFat");
        }
        if (req.minCarbs() > req.maxCarbs()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minCarbs must be <= maxCarbs");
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
