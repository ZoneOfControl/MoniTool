# MoniTool — Політика конфіденційності / Privacy Policy

_Останнє оновлення: 4 грудня 2026_

## Українською
MoniTool складається з додатка для Android і програми-агента для Windows.

- **Які дані обробляються.** Показники апаратного забезпечення вашого ПК (температури, навантаження, частоти, швидкість мережі, список процесів) і назва ПК.
- **Куди вони передаються.** Лише між вашим ПК і вашим телефоном у вашій локальній мережі. Додаток і агент не надсилають ці дані розробнику чи третім особам і не використовують аналітику чи рекламу.
- **Що зберігається на пристроях.** На телефоні зберігаються адреса й назва спарених ПК, токен доступу та налаштування. На ПК зберігається список спарених телефонів (назва моделі й токен) у `%APPDATA%\MoniTool`.
- **Мережеві запити агента.** Щоб показати пінг, агент надсилає ICMP-запити на публічний DNS-сервер (за замовчуванням 1.1.1.1). Жодних персональних даних у цих запитах немає.
- **Фон дашборду.** Агент передає на ваш телефон шпалери робочого столу, назву й значок активної програми або гри. Якщо обкладинки гри Steam немає в локальному кеші Steam, агент завантажує її з CDN Steam (у запиті є лише номер гри). Фото, яке ви вибираєте як фон, зберігається тільки на телефоні.
- **Оновлення.** Агент і версія додатка з GitHub раз на 6 годин запитують у GitHub (api.github.com) номер останньої версії, а після вашої згоди завантажують її звідти. У запиті немає жодних ваших даних, крім звичайної IP-адреси, яку бачить будь-який сайт. Перевірку можна вимкнути: у меню трею і в налаштуваннях додатка. Версія з Google Play оновлюється тільки через Google Play і до GitHub не звертається.
- **Пульт.** Коли відкрито сторінку з віджетами пульта, агент передає на телефон назву, виконавця й обкладинку треку, що грає, рівень гучності та назви й значки програм, закріплених на панелі задач. Команди з телефона (рух миші, натискання клавіш, набраний текст) виконуються на ПК і ніде не зберігаються. Керування можна вимкнути в меню трею.
- **Видалення даних.** Видаліть додаток або натисніть «Забути» біля ПК. На ПК виберіть у меню трею «Відʼєднати всі телефони» або видаліть папку `%APPDATA%\MoniTool`.
- **Контакт:** _вкажіть email розробника перед публікацією_.

## English
MoniTool consists of an Android app and a Windows agent.

- **Data processed:** your PC's hardware metrics (temperatures, loads, clocks, network speed, process list) and the PC name.
- **Where it goes:** only between your PC and your phone inside your local network. Nothing is sent to the developer or third parties. There is no analytics and no advertising.
- **Stored on devices:** the phone stores the paired PCs' address and name, an access token, and settings. The PC stores the paired phones (model name and token) in `%APPDATA%\MoniTool`.
- **Agent network requests:** to measure latency the agent sends ICMP pings to a public DNS server (1.1.1.1 by default). These pings carry no personal data.
- **Dashboard background:** the agent sends your desktop wallpaper and the active app's or game's name and icon to your phone. If a Steam game's cover art is not in Steam's local cache, the agent downloads it from the Steam CDN (the request contains only the game's id). A photo you pick as the background stays on the phone.
- **Updates:** the agent and the GitHub build of the app ask GitHub (api.github.com) for the latest version number every 6 hours and, once you agree, download it from there. The request carries none of your data beyond the IP address any website sees. The check can be turned off in the tray menu and in the app settings. The Google Play build is updated by Google Play only and never contacts GitHub.
- **Remote:** while a page with remote widgets is open, the agent sends the phone the playing track's title, artist and cover, the volume level, and the names and icons of apps pinned to the taskbar. Commands from the phone (pointer moves, key presses, typed text) run on the PC and are not stored. Control can be turned off in the tray menu.
- **Deleting data:** uninstall the app or tap "Forget" on a PC. On the PC, use the tray menu "Disconnect all phones" or delete `%APPDATA%\MoniTool`.
- **Contact:** _add the developer's email before publishing_.
