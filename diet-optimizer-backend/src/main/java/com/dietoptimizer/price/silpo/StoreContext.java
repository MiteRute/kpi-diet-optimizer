package com.dietoptimizer.price.silpo;

import java.time.Instant;

/**
 * Cached Silpo branch + delivery + available timeslot context required by product search calls.
 */
public record StoreContext(
        String branchId,
        boolean numericBranchId,
        String deliveryType,
        String timeslotStart,
        String timeslotEnd,
        Instant cachedAt
) {
    public Object branchIdValue() {
        if (numericBranchId && branchId != null) {
            try {
                return Long.parseLong(branchId);
            } catch (NumberFormatException ignored) {
                return branchId;
            }
        }
        return branchId;
    }
}
