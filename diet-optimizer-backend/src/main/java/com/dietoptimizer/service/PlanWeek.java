package com.dietoptimizer.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/**
 * Правила тижня плану харчування: план завжди триває з понеділка по неділю.
 */
public final class PlanWeek {

    /** Часовий пояс користувачів: «сьогодні» рахуємо за Києвом, а не за UTC сервера. */
    public static final ZoneId PLAN_ZONE = ZoneId.of("Europe/Kyiv");

    private PlanWeek() {
    }

    /** Понеділок тижня, до якого належить дата. */
    public static LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /**
     * Початок тижня за замовчуванням: у суботу та неділю — наступний понеділок
     * (поточний тиждень майже минув), інакше — понеділок поточного тижня.
     */
    public static LocalDate defaultStart(LocalDate today) {
        DayOfWeek dow = today.getDayOfWeek();
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
            return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        }
        return mondayOf(today);
    }

    /** Понеділок тижня плану: запитана дата нормалізується до понеділка, без дати — правило за замовчуванням. */
    public static LocalDate resolveStart(LocalDate requested, LocalDate today) {
        return requested != null ? mondayOf(requested) : defaultStart(today);
    }

    /** На скільки тижнів уперед можна скласти план (від понеділка поточного тижня). */
    public static final int MAX_WEEKS_AHEAD = 2;

    /** Найраніший понеділок для нового плану: поточний тиждень. */
    public static LocalDate minStart(LocalDate today) {
        return mondayOf(today);
    }

    /** Найпізніший понеділок для нового плану: поточний тиждень + {@value #MAX_WEEKS_AHEAD}. */
    public static LocalDate maxStart(LocalDate today) {
        return mondayOf(today).plusWeeks(MAX_WEEKS_AHEAD);
    }

    /** Чи можна скласти план на тиждень з цим понеділком: не в минулому і не далі двох тижнів уперед. */
    public static boolean isAllowedStart(LocalDate monday, LocalDate today) {
        return !monday.isBefore(minStart(today)) && !monday.isAfter(maxStart(today));
    }

    /** Чи належить план із заданою датою початку до тижня, що починається з monday (у т. ч. старі плани не з понеділка). */
    public static boolean sameWeek(LocalDate planStart, LocalDate monday) {
        return planStart != null && mondayOf(planStart).equals(monday);
    }
}
