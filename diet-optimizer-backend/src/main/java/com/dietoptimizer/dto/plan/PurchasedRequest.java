package com.dietoptimizer.dto.plan;

/** Позначка «Я купив(ла)»: true — кошик куплено, false — зняти позначку. */
public record PurchasedRequest(boolean purchased) {}
