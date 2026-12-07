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
        Instant cachedAt,
        /** «Одеса, вул. …» — для логів; null, якщо магазин не знайдено в silpo_list_branches. */
        String branchName,
        /** Звідки магазин: «cart» — кошик користувача, інакше — запасний варіант. */
        String source
) {
    public StoreContext(String branchId, boolean numericBranchId, String deliveryType, String timeslotStart,
                        String timeslotEnd, Instant cachedAt) {
        this(branchId, numericBranchId, deliveryType, timeslotStart, timeslotEnd, cachedAt, null, null);
    }

    /** «1edb6b68-… (Одеса, вул. …; cart)» для логів. */
    public String describe() {
        return branchId + " (" + (branchName != null ? branchName : "назва невідома")
                + (source != null ? "; " + source : "") + ")";
    }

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
