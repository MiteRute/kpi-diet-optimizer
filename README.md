# Diet Optimizer

Застосунок складає меню на тиждень під ваші калорії, бюджет і запаси, а потім формує кошик покупок з товарами й цінами Сільпо.

## Запуск сервера

Потрібен Docker.

```bash
cd diet-optimizer-backend
cp .env.example .env    # заповніть значення CHANGE_ME
docker compose up -d --build
```

Сервер працює на `http://localhost:8080`.

## Android

```bash
cd diet-optimizer-android
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
adb reverse tcp:8080 tcp:8080
```
