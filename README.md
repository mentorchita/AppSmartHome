# Smart Home — Android-застосунок для Keyestudio KS5009 (ESP32 PLUS)

Керування макетом розумного будинку через **Bluetooth LE** або **Wi-Fi (TCP)** з однаковим набором функцій.
Інтерфейс — українською. Kotlin 2.0, Jetpack Compose + Material 3, MVVM (ViewModel + StateFlow).

> Застосунок працює з прошивкою `SmartHome_KS5009.ino` (власний протокол).
> **Він не сумісний з офіційним додатком Keyestudio** (там порт 80 і літери a..P), і навпаки.

## Збірка

Потрібно: Android Studio (Ladybug+) або JDK 17 + Android SDK 36.

```bash
# одноразово, якщо немає gradle-wrapper.jar (Android Studio робить це сама):
gradle wrapper --gradle-version 8.11.1

./gradlew assembleDebug     # app/build/outputs/apk/debug/
./gradlew test              # unit-тести (протокол, парсер, Морзе, ViewModel)
./gradlew assembleRelease   # R8 + shrink; підписується debug-ключем для перевірки
```

Для публікації замініть `signingConfig` у `app/build.gradle.kts` на власний keystore.

- `minSdk 24`, `targetSdk/compileSdk 36`, JVM 17, `applicationId = namespace = com.example.smarthome`.
- Зовнішніх BLE/мережевих бібліотек немає: лише `BluetoothGatt`, `BluetoothLeScanner`, `java.net.Socket`, `NsdManager`.

## Підключення

### Bluetooth LE
1. Перемикач **Bluetooth**.
2. **Сканувати** → дозволи (Android 12+: «Пристрої поблизу»; Android ≤ 11: геолокація, яка має бути увімкнена) → за потреби запит на увімкнення Bluetooth.
3. Оберіть `SmartHome-ESP32` (сервіс FFE0) → **Підключитися**. «Показати всі пристрої» знімає фільтр.

Прошивка рекламує сервіс `FFE0`, характеристика `FFE1` (write + notify), сумісно з HM-10.
Підключення вважається готовим лише після `onDescriptorWrite` для CCCD; далі `requestMtu(247)` (не критично).

### Wi-Fi, режим STA (домашня мережа)
1. У прошивці задайте `WIFI_SSID` / `WIFI_PASS` (2.4 ГГц) і `AUTH_TOKEN`.
2. Телефон — у тій самій мережі. Перемикач **Wi-Fi**: пристрій з'явиться в списку mDNS (`_smarthome._tcp`, `smarthome.local`) — або введіть `хост:порт` вручну (порт за замовчуванням `8080`).
3. Введіть **токен** (зберігається в `EncryptedSharedPreferences`) → **Підключитися**.

### Wi-Fi, режим точки доступу (AP)
Якщо STA не підключилась, ESP32 створює мережу `SmartHome-AP` (пароль із прошивки, за замовчуванням `smarthome123`).
Підключіть телефон до неї, введіть адресу **`192.168.4.1:8080`** і токен.
Мобільний інтернет у цій мережі недоступний — це нормально.

### Автентифікація (лише Wi-Fi)
Прошивка сама шле `auth_required#`, якщо `AUTH_TOKEN` не порожній. Тому застосунок після TCP-підключення коротко чекає на це повідомлення:
- прийшло й токен заданий → надсилається `p<токен>#`; `auth_ok#` → готово, `auth_fail#` → помилка й розрив;
- прийшло, а токена немає → «пристрій вимагає токен»;
- не прийшло → пристрій без автентифікації, підключення готове.

Після кожного успішного підключення (будь-яким транспортом) надсилається `x`, потім `i`, `k`, `o` з паузою ~100 мс.

## Протокол (джерело істини — шапка `SmartHome_KS5009.ino`)

Текстовий, UTF-8, однаковий для BLE і Wi-Fi. Відповіді завершуються `#`.

### Команди застосунок → пристрій
| Функція | Команда | Відповідь |
|---|---|---|
| LED повна яскравість / вимк. | `a` / `b` | `LED_ON# PWM_255#` / `LED_OFF# PWM_0#` |
| Яскравість LED 0–255 | `v<N>#` | `PWM_<N>#` + `LED_ON#`/`LED_OFF#` |
| RGB біла / вимк. | `c` / `d` | `RGB_FFFFFF#` / `RGB_000000#` |
| Колір RGB | `r<RRGGBB>#` | `RGB_<RRGGBB>#` |
| Охорона вкл / викл | `m` / `n` | `armed#` / `disarmed#` |
| Газ / пара-вода / клімат | `i` / `k` / `o` | `i0#`\|`i1#` / `k<N>#` / `temp<N># hum<N>#` |
| Мелодія 1 / 2 / стоп | `e` / `f` / `g` | `MUSIC_1#` / `MUSIC_2#` / `MUSIC_OFF#` |
| Вентилятор стоп / 0–255 | `s` / `w<N>#` | `FAN_0#` / `FAN_<N>#` |
| Вікно 0–130° | `t<N>#` | `WINDOW_<N>#` |
| Двері 0–165° | `u<N>#` | `DOOR_<N>#` |
| Знімок стану | `x` | усі підтвердження + датчики |
| Автентифікація | `p<токен>#` | `auth_ok#` / `auth_fail#` |

Команди `h`, `j`, `l` не використовуються (датчиків світла й ґрунту в наборі немає; зняття охорони — через `n`).
Значення в `Command.encode()` обмежуються межами прошивки.

### Повідомлення пристрій → застосунок
- Датчики (кожні 10 с): `i0#`/`i1#`, `k<N>#`, `temp<N>#`, `hum<N>#`.
- Події: `danger#`, `rain#`, `armed#`, `disarmed#`, `motion#` (тривога; вібрація + сповіщення), `motion_ok#` (лише інформація).
- Підтвердження: `LED_ON#`, `LED_OFF#`, `PWM_<N>#`, `RGB_<hex>#`, `FAN_<N>#`, `WINDOW_<N>#`, `DOOR_<N>#`, `MUSIC_1#`, `MUSIC_2#`, `MUSIC_OFF#`.
- Автентифікація: `auth_ok#`, `auth_fail#`, `auth_required#`.

Правила: стан UI береться **лише з підтверджень пристрою**; події розсилаються всім клієнтам (BLE і Wi-Fi), тож зміни з іншого пристрою видно в UI.
`danger#`/`rain#` пристрій повторює на кожен запит, тому системні сповіщення про газ і дощ не частіше ніж раз на 30 с і без вібрації (вібрація — лише для `motion#`).
Парсер накопичує буфер, ділить по `#`, прибирає `\r`, `\n`, пробіли; префікси `temp`/`hum` розбираються раніше за однобуквені; невідоме логується й ігнорується.

## Калібрування
Константи в `protocol/Command.kt` (`DeviceLimits`) — орієнтовні значення з офіційних прикладів KS5009:
`WINDOW_MAX_ANGLE = 130`, `DOOR_MAX_ANGLE = 165`, `WATER_RAIN_THRESHOLD = 800`. Мають збігатися з прошивкою; відкалібруйте на своєму макеті.
Пароль Морзе (`.--.-.`) — `DeviceLimits.MORSE_PASSWORD`.

## Структура
```
app/src/main/java/com/example/smarthome/
├─ MainActivity.kt                 # лише setContent
├─ SmartHomeApplication.kt         # контейнер залежностей (з'єднання живе тут)
├─ transport/Transport.kt          # інтерфейс, ConnectionState, політика перепідключення
├─ transport/ble/                  # BleScanner, BleTransport, BleUuids
├─ transport/wifi/                 # WifiTransport (TCP), WifiDiscovery (NSD)
├─ protocol/                       # Command (encode), IncomingParser → DeviceEvent
├─ domain/MorsePassword.kt
├─ data/                           # SmartHomeRepository, SettingsStore (DataStore + шифрований токен)
├─ ui/                             # MainViewModel, UiState, екрани, components/, theme/
└─ util/                           # Permissions (BleGate), AlertHandler, AppLog
```

## Поведінка
- Перемикання Bluetooth ↔ Wi-Fi без перезапуску: попередній транспорт відключається.
- Автоперепідключення: до 3 спроб із наростаючою паузою (1,5 / 3 / 4,5 с) після несподіваного розриву; статус видно в UI. У фоні — призупиняється.
- Поки з'єднання немає, елементи керування неактивні.
- Release: R8 увімкнено (`proguard-rules.pro`).

## Відомі обмеження
- Токен Wi-Fi передається відкритим TCP — це обмеження протоколу прошивки.
- `smarthome.local` резолвиться системою не на всіх Android; користуйтеся списком mDNS або IP.
