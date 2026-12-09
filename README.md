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
cp .env.example .env
# замініть CHANGE_ME у .env; ключ JWT: openssl rand -base64 48
docker compose up -d --build
```

Налаштування беруться з файлу `.env` поруч із `docker-compose.yml` (у репозиторій не додається): `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `APP_JWT_SECRET`, `MAIL_*`, `GOOGLE_WEB_CLIENT_ID`, `SILPO_*`. Без `APP_JWT_SECRET` (або з ключем коротшим за 32 байти) backend не стартує. API доступне на `http://localhost:8080`, документація Swagger: `http://localhost:8080/swagger-ui.html`.

Значення за замовчуванням у `docker-compose.yml` (назва бази, користувач, пароль, порти) призначені лише для локальної розробки. Порти PostgreSQL і backend відкриті тільки на `127.0.0.1`: PostgreSQL на `127.0.0.1:5433` (усередині Docker 5432, змінна `POSTGRES_PORT`), backend на `127.0.0.1:8080`. Для запуску backend поза Docker (`./gradlew bootRun`) адреса бази за замовчуванням `jdbc:postgresql://localhost:5433/diet_optimizer`.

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
