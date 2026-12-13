import Foundation

/// Menu texts in the languages the phone app speaks; the Mac's first preferred language decides, English otherwise.
enum L {
    private static let lang: String = {
        let code = String((Locale.preferredLanguages.first ?? "en").prefix(2))
        return ["en", "uk", "ru", "de", "es", "it", "pt"].contains(code) ? code : "en"
    }()

    /// en, uk, ru, de, es, it, pt
    private static func t(_ v: String...) -> String {
        let i = ["en", "uk", "ru", "de", "es", "it", "pt"].firstIndex(of: lang) ?? 0
        return v[i]
    }

    static var phone: String { t("Phone", "Телефон", "Телефон", "Telefon", "Teléfono", "Telefono", "Telefone") }
    static var connectPhone: String { t("Connect phone…", "Підключити телефон…", "Подключить телефон…", "Telefon verbinden…",
                                        "Conectar teléfono…", "Collega telefono…", "Conectar telefone…") }
    static func code(_ c: String) -> String {
        t("Code for the phone: ", "Код для телефона: ", "Код для телефона: ", "Code für das Telefon: ", "Código para el teléfono: ",
          "Codice per il telefono: ", "Código para o telefone: ") + c
    }
    static var noPhones: String { t("No phones connected", "Телефони не підключені", "Телефоны не подключены", "Kein Telefon verbunden",
                                    "Ningún teléfono conectado", "Nessun telefono collegato", "Nenhum telefone conectado") }
    static func connected(_ d: String) -> String {
        t("Connected: ", "Підключено: ", "Подключено: ", "Verbunden: ", "Conectado: ", "Collegato: ", "Conectado: ") + d
    }
    static var allowControl: String { t("Allow control from phone", "Дозволити керування з телефона", "Разрешить управление с телефона",
                                        "Steuerung vom Telefon erlauben", "Permitir control desde el teléfono", "Consenti controllo dal telefono",
                                        "Permitir controle pelo telefone") }
    static var grantAccess: String { t("Allow mouse and keyboard control…", "Дозволити керування мишею й клавіатурою…",
                                       "Разрешить управление мышью и клавиатурой…", "Maus- und Tastatursteuerung erlauben…",
                                       "Permitir control del ratón y el teclado…", "Consenti controllo di mouse e tastiera…",
                                       "Permitir controle do mouse e do teclado…") }
    static var openAtLogin: String { t("Open at login", "Запускати під час входу", "Запускать при входе", "Beim Anmelden öffnen",
                                       "Abrir al iniciar sesión", "Apri al login", "Abrir ao iniciar sessão") }
    static var forgetAll: String { t("Forget all phones", "Забути всі телефони", "Забыть все телефоны", "Alle Telefone vergessen",
                                     "Olvidar todos los teléfonos", "Dimentica tutti i telefoni", "Esquecer todos os telefones") }
    static var downloads: String { t("Download the latest version", "Завантажити останню версію", "Скачать последнюю версию",
                                     "Neueste Version herunterladen", "Descargar la última versión", "Scarica l'ultima versione",
                                     "Baixar a versão mais recente") }
    static var quit: String { t("Quit MoniTool", "Вийти з MoniTool", "Выйти из MoniTool", "MoniTool beenden", "Salir de MoniTool",
                                "Esci da MoniTool", "Sair do MoniTool") }
    static var ok: String { t("OK", "OK", "OK", "OK", "Aceptar", "OK", "OK") }
    static var pairText: String {
        t("Open MoniTool on the phone (same Wi-Fi as this Mac), tap this Mac and enter the code:",
          "Відкрийте MoniTool на телефоні (та сама Wi-Fi, що й у цього Мака), торкніться цього Мака й введіть код:",
          "Откройте MoniTool на телефоне (та же Wi-Fi, что и у этого Мака), нажмите на этот Мак и введите код:",
          "Öffnen Sie MoniTool auf dem Telefon (im selben WLAN wie dieser Mac), tippen Sie auf diesen Mac und geben Sie den Code ein:",
          "Abre MoniTool en el teléfono (misma Wi-Fi que este Mac), toca este Mac e introduce el código:",
          "Apri MoniTool sul telefono (stessa Wi-Fi di questo Mac), tocca questo Mac e inserisci il codice:",
          "Abra o MoniTool no telefone (mesma Wi-Fi deste Mac), toque neste Mac e digite o código:")
    }
    static func paired(_ d: String) -> String {
        t("Phone connected: ", "Телефон підключено: ", "Телефон подключён: ", "Telefon verbunden: ", "Teléfono conectado: ",
          "Telefono collegato: ", "Telefone conectado: ") + d
    }
    static var moveTitle: String { t("Move MoniTool to Applications?", "Перемістити MoniTool у Програми?", "Переместить MoniTool в Программы?",
                                     "MoniTool in den Ordner „Programme“ bewegen?", "¿Mover MoniTool a Aplicaciones?",
                                     "Spostare MoniTool in Applicazioni?", "Mover o MoniTool para Aplicativos?") }
    static var moveText: String {
        t("From there it starts by itself when you log in, and the Downloads folder can be cleaned safely.",
          "Звідти він сам запускатиметься під час входу, а папку «Завантаження» можна буде спокійно чистити.",
          "Оттуда он сам будет запускаться при входе, а папку «Загрузки» можно будет спокойно чистить.",
          "Von dort startet es beim Anmelden von selbst, und der Download-Ordner kann gefahrlos aufgeräumt werden.",
          "Desde ahí se abrirá solo al iniciar sesión y podrás vaciar Descargas sin problema.",
          "Da lì si avvierà da solo al login e potrai svuotare Download senza problemi.",
          "De lá ele abre sozinho ao iniciar sessão, e a pasta Downloads pode ser limpa sem problemas.")
    }
    static var move: String { t("Move", "Перемістити", "Переместить", "Bewegen", "Mover", "Sposta", "Mover") }
    static var notNow: String { t("Not now", "Не зараз", "Не сейчас", "Nicht jetzt", "Ahora no", "Non ora", "Agora não") }
    static var accessTitle: String { t("Allow control from the phone", "Дозвольте керування з телефона", "Разрешите управление с телефона",
                                       "Steuerung vom Telefon erlauben", "Permite el control desde el teléfono", "Consenti il controllo dal telefono",
                                       "Permita o controle pelo telefone") }
    static var accessText: String {
        t("For the trackpad, keyboard and media buttons on the phone, macOS needs MoniTool turned on in System Settings → Privacy & Security → Accessibility. Readings work without it.",
          "Щоб тачпад, клавіатура й медіакнопки на телефоні працювали, macOS потрібно увімкнути MoniTool у Системних параметрах → Конфіденційність і безпека → Універсальний доступ. Показники працюють і без цього.",
          "Чтобы тачпад, клавиатура и медиакнопки на телефоне работали, в macOS нужно включить MoniTool в Системных настройках → Конфиденциальность и безопасность → Универсальный доступ. Показатели работают и без этого.",
          "Für Trackpad, Tastatur und Medientasten auf dem Telefon muss MoniTool in Systemeinstellungen → Datenschutz & Sicherheit → Bedienungshilfen aktiviert sein. Die Messwerte funktionieren auch ohne.",
          "Para el panel táctil, el teclado y los botones multimedia del teléfono, activa MoniTool en Ajustes del Sistema → Privacidad y seguridad → Accesibilidad. Las lecturas funcionan sin ello.",
          "Per touchpad, tastiera e tasti multimediali del telefono, attiva MoniTool in Impostazioni di Sistema → Privacy e sicurezza → Accessibilità. Le letture funzionano anche senza.",
          "Para o touchpad, o teclado e os botões de mídia do telefone, ative o MoniTool em Ajustes do Sistema → Privacidade e Segurança → Acessibilidade. As leituras funcionam sem isso.")
    }
    static var openSettings: String { t("Open Settings", "Відкрити параметри", "Открыть настройки", "Einstellungen öffnen",
                                        "Abrir Ajustes", "Apri Impostazioni", "Abrir Ajustes") }
}
