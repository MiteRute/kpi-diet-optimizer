# Diet Optimizer

Застосунок, який складає меню на тиждень під цілі користувача (калорії, білки, жири, вуглеводи), тижневий бюджет, час на готування і домашні запаси, а потім формує кошик покупок з реальними товарами й цінами Сільпо. Меню підбирає оптимізаційна модель CP-SAT.

## Стек

- **Backend:** Java 21, Spring Boot 3.4, Spring Security (JWT), PostgreSQL 16, Flyway, Google OR-Tools (CP-SAT).
- **Android:** Kotlin, Jetpack Compose, Material 3, Retrofit.
- **Інфраструктура:** Docker Compose (PostgreSQL і backend).

Докладний опис моделі, API та екранів: [`diet-optimizer-backend/SPEC.md`](diet-optimizer-backend/SPEC.md).

## Запуск backend

```bash
cd diet-optimizer-backend
docker compose up -d --build
```

Налаштування беруться зі змінних середовища або файлу `.env` поруч із `docker-compose.yml` (у репозиторій не додається): `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `APP_JWT_SECRET`, `MAIL_*`, `GOOGLE_WEB_CLIENT_ID`, `SILPO_*`. API доступне на `http://localhost:8080`, документація Swagger: `http://localhost:8080/swagger-ui.html`.

## Збірка Android

```bash
cd diet-optimizer-android
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. Застосунок звертається до `http://127.0.0.1:8080/`; на пристрої або емуляторі перенаправте порт: `adb reverse tcp:8080 tcp:8080`. Для входу через Google додайте `GOOGLE_WEB_CLIENT_ID` у `local.properties`.

## Тести

```bash
cd diet-optimizer-backend && ./gradlew test
cd diet-optimizer-android && ./gradlew testDebugUnitTest
```

Потрібен JDK 21. Експерименти на копії бази (`experimentTest`) у звичайний запуск тестів не входять.
