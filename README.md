# MoniTool

Моніторинг ПК з телефону по Wi-Fi: температури, навантаження, частоти, вентилятори, напруги, мережа і пінг у реальному часі на «скляному» дашборді.

```
┌──────────── Windows PC ────────────┐         Wi-Fi (LAN)        ┌──── Android ────┐
│ MoniTool Agent (tray)              │  UDP 47801  discovery  ◄── │ MoniTool app    │
│  LibreHardwareMonitor → Sampler ──►│  WS  47800  snapshots  ──► │ Jetpack Compose │
└────────────────────────────────────┘                            └─────────────────┘
```

## Завантажити
- 📱 **Android:** [MoniTool.apk](https://github.com/ZoneOfControl/MoniTool/releases/latest/download/MoniTool.apk)
- 💻 **Windows:** [MoniToolAgent.exe](https://github.com/ZoneOfControl/MoniTool/releases/latest/download/MoniToolAgent.exe) (без встановлення .NET)

Інструкція — на сторінці [релізу](https://github.com/ZoneOfControl/MoniTool/releases/latest).

| Папка | Що там |
|---|---|
| `agent/` | Windows-агент: C# .NET 8, WinForms tray, Kestrel WebSocket, LibreHardwareMonitor |
| `android/` | Android-додаток: Kotlin, Jetpack Compose, OkHttp |
| `docs/PROTOCOL.md` | Протокол обміну агент ⇄ телефон |
| `docs/PRIVACY.md` | Політика конфіденційності (потрібна для Google Play) |
| `tools/` | Генератор іконок, тест протоколу |

## Що показує

- **CPU:** навантаження загальне й по ядрах, температура (пакет і кожне ядро), частота, потужність, напруга.
- **GPU (NVIDIA / AMD / Intel):** навантаження, температура ядра й hotspot, VRAM, частоти, потужність, вентилятор.
- **RAM:** зайнято / всього.
- **Диски:** заповненість томів, температура SSD/HDD, швидкість читання й запису, активність.
- **Мережа:** швидкість ↓/↑, пінг в інтернет (1.1.1.1), джитер, втрати пакетів, затримка телефон ⇄ ПК.
- **Вентилятори материнської плати, батарея ноутбука, топ процесів.**
- **Усі датчики:** повний список з поточним і максимальним значенням.

### Скіни показників
Рідке скло (лінійні графіки) · Кіберпанк (неонові сегменти, ретровейв-сітка) · Стімпанк (латунні стрілочні манометри, шестерні) · Піксель-аніме (піксельні стовпчики, нічне місто) · Ретро 60-х (хромовані спідометри, сонячні промені).

### Фон
- **Стиль скіна:** анімована сцена вибраного скіна.
- **Своя картинка:** фото з галереї телефона.
- **Як на ПК:** шпалери робочого столу; оновлюються, щойно ви їх зміните (працює і для слайд-шоу Windows).
- **Під гру:** обкладинка гри Steam, яка зараз запущена (широка в альбомному режимі, вертикальна в портретному); для інших ігор — її значок.
- **Під повноекранну програму:** те саме для будь-якої програми на весь екран.

Для фото є повзунки розмиття й затемнення.

> Температури CPU, дисків і вентилятори потребують запуску агента **від адміністратора**
> (у меню трею є пункт «Перезапустити від адміністратора»; автозапуск через Планувальник завдань запускає його з правами одразу).

## Збірка

### Агент (Windows)
Потрібен .NET 8 SDK.
```powershell
cd agent
dotnet run -c Release
# окремий .exe без потреби ставити .NET:
dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o ../dist/agent
```

### Android
Потрібен Android Studio (або JDK 17+ і Android SDK).
```powershell
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew bundleRelease        # .aab для Google Play (потрібен ключ підпису)
```

### Тест протоколу без телефона
```powershell
node tools/test_agent.mjs <код з вікна агента>
```

## Як користуватися
1. Запустіть MoniTool Agent на ПК: з'явиться значок у треї і вікно з 6-значним кодом.
2. Відкрийте MoniTool на телефоні в тій самій Wi-Fi мережі. ПК знайдеться автоматично (або введіть IP вручну).
3. Введіть код. Телефон запам'ятає ПК і далі підключатиметься сам.

## Публікація в Google Play — чекліст
- [ ] Акаунт розробника Google Play (одноразово $25). Для особистих акаунтів потрібне закрите тестування: 12 тестувальників протягом 14 днів.
- [ ] Ключ підпису (upload key) → `keystore.properties` (не комітити!) і Play App Signing.
- [ ] `./gradlew bundleRelease` → завантажити `.aab`.
- [ ] Політика конфіденційності на публічному URL (наприклад, GitHub Pages з `docs/PRIVACY.md`).
- [ ] Data safety: «дані не збираються й не передаються третім особам».
- [ ] Скриншоти телефону й планшета, іконка 512×512 (`docs/icon-512.png`), feature graphic 1024×500.
- [ ] Посилання на завантаження агента для Windows в описі (GitHub Releases).
- [ ] Монетизація: `Pro.kt` уже ділить функції на безкоштовні й Pro. Для продажу треба підключити Google Play Billing.

## Ліцензії сторонніх компонентів
- [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor): MPL-2.0
- [OkHttp](https://github.com/square/okhttp): Apache-2.0
- AndroidX / Jetpack Compose: Apache-2.0
