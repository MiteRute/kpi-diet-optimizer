package com.dietoptimizer.android.ui.viewmodel

import com.dietoptimizer.android.data.remote.ProfileResponse

/**
 * Правила єдиного стану профілю. Джерело правди: збережений профіль `DietUiState.profile`
 * (картка «Параметри харчування», рядок параметрів на порожньому тижні). Чернетка `profileDraft`
 * живе лише під час редагування і на вході в редагування береться зі збереженого профілю,
 * тож незбережені зміни не «прилипають» до форми.
 */
object ProfileState {

    /** Чернетка на вході в редагування: збережений профіль, якщо він є; інакше поточна (перше налаштування). */
    fun draftForEdit(saved: ProfileResponse?, current: ProfileDraft): ProfileDraft =
        saved?.let(ProfileDraft::fromResponse) ?: current

    /**
     * Профіль, який залишається в стані після фонового завантаження. Якщо за час завантаження профіль
     * зберегли ([revisionAtStart] != [currentRevision]), завантажене значення застаріле і не перезаписує
     * збережене.
     */
    fun afterLoad(
        current: ProfileResponse?,
        loaded: ProfileResponse?,
        revisionAtStart: Int,
        currentRevision: Int
    ): ProfileResponse? =
        if (revisionAtStart != currentRevision) current else loaded
}
