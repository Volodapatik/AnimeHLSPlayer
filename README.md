# Anime HLS Player

Native Android (Kotlin) додаток для онлайн-перегляду аніме з парсингом HLS-потоків (.m3u8) та відтворенням через AndroidX Media3 ExoPlayer.

## Можливості

- HTTP-парсинг сторінок [v1.animeon.co](https://v1.animeon.co/) (і сумісних)
- Пошук прямого посилання на `master.m3u8` (домен `mochi.animeon.cloud` + fallback)
- Відтворення HLS через **Media3 ExoPlayer**
- Стандартні контролери: Play/Pause, перемотка ±10 с, повноекранний режим
- Темна тема за замовчуванням
- Текстове поле + кнопка «Дивитися» + тестове посилання

## Технології

- Kotlin + Coroutines
- OkHttp
- AndroidX Media3 (ExoPlayer + HLS + UI)
- Material 3 (Dark)
- ViewBinding

## Збірка

### Локально
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`

### GitHub Actions
При кожному push у `main` автоматично збирається debug APK і завантажується як Artifact (`app-debug`).

Також можна запустити вручну через **Actions → Android CI - Build Debug APK → Run workflow**.

## Структура

```
app/
  src/main/
    java/com/animehlsplayer/
      MainActivity.kt          # Введення URL + парсинг
      PlayerActivity.kt        # ExoPlayer
      network/StreamParser.kt  # OkHttp + regex
    res/
      layout/
      values/
```

## Примітка

Додаток призначений лише для освітніх/особистих цілей. Поважайте авторські права правовласників контенту.
