package com.monitool.app.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monitool.app.data.BgMode
import com.monitool.app.data.WidgetGroup
import com.monitool.app.data.WidgetType
import com.monitool.app.ui.SkinId
import java.util.Locale

/** Languages the app speaks. [code] is what Settings stores; "" there means "follow the phone". */
enum class Lang(val code: String, val native: String) {
    EN("en", "English"),
    UK("uk", "Українська"),
    RU("ru", "Русский"),
    DE("de", "Deutsch"),
    ES("es", "Español"),
    IT("it", "Italiano"),
    PT("pt", "Português"),
    ;

    companion object {
        fun of(code: String): Lang? = entries.firstOrNull { it.code == code }

        /** The phone's language if we have it, otherwise English. */
        fun system(): Lang = of(Locale.getDefault().language) ?: EN

        fun resolve(code: String): Lang = of(code) ?: system()
    }
}

object I18n {
    /** Compose state: every text that reads it redraws by itself when the language changes. */
    var lang by mutableStateOf(Lang.system())

    /** For month and weekday names. */
    val locale: Locale get() = Locale.forLanguageTag(lang.code)
}

/** Every string in all languages, always in this order: en, uk, ru, de, es, it, pt. */
fun tr(en: String, uk: String, ru: String, de: String, es: String, it: String, pt: String): String = when (I18n.lang) {
    Lang.EN -> en
    Lang.UK -> uk
    Lang.RU -> ru
    Lang.DE -> de
    Lang.ES -> es
    Lang.IT -> it
    Lang.PT -> pt
}

/**
 * All user-visible text of the app. Names of things on the PC that the agent shows (tray menu items,
 * Windows dialogs) are quoted the way Windows and the agent show them in that language.
 */
@Suppress("unused")
object S {
    /* ------------------------------------------------------------------ common */
    val back get() = tr("← Back", "← Назад", "← Назад", "← Zurück", "← Atrás", "← Indietro", "← Voltar")
    val cancel get() = tr("Cancel", "Скасувати", "Отмена", "Abbrechen", "Cancelar", "Annulla", "Cancelar")
    val noData get() = tr("no data", "немає даних", "нет данных", "keine Daten", "sin datos", "nessun dato", "sem dados")
    val settings get() = tr("Settings", "Налаштування", "Настройки", "Einstellungen", "Ajustes", "Impostazioni", "Configurações")
    val ms get() = tr("ms", "мс", "мс", "ms", "ms", "ms", "ms")
    val sec get() = tr("s", "с", "с", "s", "s", "s", "s")
    val mb get() = tr("MB", "МБ", "МБ", "MB", "MB", "MB", "MB")
    fun msValue(v: Double) = "%.0f ".format(v) + ms
    fun uptime(d: Long, h: Long, m: Long): String {
        val (dd, hh, mm) = when (I18n.lang) {
            Lang.EN, Lang.ES, Lang.PT -> Triple("d", "h", "m")
            Lang.UK -> Triple("д", "г", "хв")
            Lang.RU -> Triple("д", "ч", "мин")
            Lang.DE -> Triple("T", "h", "min")
            Lang.IT -> Triple("g", "h", "min")
        }
        return (if (d > 0) "$d$dd " else "") + "$h$hh $m$mm"
    }

    /* ------------------------------------------------------------------ connect */
    val tagline get() = tr("PC monitoring over Wi-Fi", "Моніторинг ПК по Wi-Fi", "Мониторинг ПК по Wi-Fi", "PC-Überwachung über WLAN",
        "Monitorización del PC por Wi-Fi", "Monitoraggio del PC via Wi-Fi", "Monitoramento do PC via Wi-Fi")
    val myPcs get() = tr("My PCs", "Мої ПК", "Мои ПК", "Meine PCs", "Mis PC", "I miei PC", "Meus PCs")
    val online get() = tr("online", "у мережі", "в сети", "online", "en línea", "online", "online")
    val foundOnNetwork get() = tr("Found on the network", "Знайдено в мережі", "Найдено в сети", "Im Netzwerk gefunden",
        "Encontrados en la red", "Trovati nella rete", "Encontrados na rede")
    val refresh get() = tr("Refresh", "Оновити", "Обновить", "Aktualisieren", "Actualizar", "Aggiorna", "Atualizar")
    val newPc get() = tr("new", "новий", "новый", "neu", "nuevo", "nuovo", "novo")
    val noNewPcs get() = tr(
        "No new PCs found. To connect a computer:\n\n1. Send yourself the MoniTool Agent link and open it on a Windows PC:",
        "Нових ПК не знайдено. Щоб підключити компʼютер:\n\n1. Надішліть собі посилання на MoniTool Agent і відкрийте його на ПК з Windows:",
        "Новых ПК не найдено. Чтобы подключить компьютер:\n\n1. Отправьте себе ссылку на MoniTool Agent и откройте её на ПК с Windows:",
        "Keine neuen PCs gefunden. So verbinden Sie einen Computer:\n\n1. Senden Sie sich den Link zu MoniTool Agent und öffnen Sie ihn auf einem Windows-PC:",
        "No se encontraron PC nuevos. Para conectar un ordenador:\n\n1. Envíate el enlace de MoniTool Agent y ábrelo en un PC con Windows:",
        "Nessun nuovo PC trovato. Per collegare un computer:\n\n1. Invia a te stesso il link di MoniTool Agent e aprilo su un PC Windows:",
        "Nenhum PC novo encontrado. Para conectar um computador:\n\n1. Envie para você mesmo o link do MoniTool Agent e abra-o em um PC com Windows:",
    )
    val sendLink get() = tr("Send link", "Надіслати посилання", "Отправить ссылку", "Link senden", "Enviar enlace", "Invia link", "Enviar link")
    val copy get() = tr("Copy", "Скопіювати", "Скопировать", "Kopieren", "Copiar", "Copia", "Copiar")
    val installSteps get() = tr(
        "2. Run the downloaded MoniToolAgent.exe. If Windows shows “Windows protected your PC”, choose “More info” → “Run anyway”. " +
            "When asked for administrator rights, click “Yes”: without them temperatures and fans are not visible.\n" +
            "3. Keep the phone on the same Wi-Fi network: the PC will appear here, then enter the code from its screen.",
        "2. Запустіть завантажений MoniToolAgent.exe. Якщо Windows покаже «Windows захистила ваш ПК» — " +
            "«Докладніше» → «Однаково запустити». На запит прав адміністратора натисніть «Так»: " +
            "без них не видно температур і вентиляторів.\n" +
            "3. Тримайте телефон у тій самій Wi-Fi мережі: ПК зʼявиться тут, введіть код з його екрана.",
        "2. Запустите скачанный MoniToolAgent.exe. Если Windows покажет «Система Windows защитила ваш компьютер» — " +
            "«Подробнее» → «Выполнить в любом случае». На запрос прав администратора нажмите «Да»: " +
            "без них не видно температур и вентиляторов.\n" +
            "3. Держите телефон в той же Wi-Fi сети: ПК появится здесь, введите код с его экрана.",
        "2. Starten Sie die heruntergeladene MoniToolAgent.exe. Zeigt Windows „Der Computer wurde durch Windows geschützt“, " +
            "wählen Sie „Weitere Informationen“ → „Trotzdem ausführen“. Bei der Frage nach Administratorrechten auf „Ja“ klicken: " +
            "ohne sie sind Temperaturen und Lüfter nicht sichtbar.\n" +
            "3. Lassen Sie das Telefon im selben WLAN: Der PC erscheint hier, dann den Code von seinem Bildschirm eingeben.",
        "2. Ejecuta el MoniToolAgent.exe descargado. Si Windows muestra «Windows protegió su PC», elige «Más información» → " +
            "«Ejecutar de todas formas». Cuando pida permisos de administrador, pulsa «Sí»: sin ellos no se ven las temperaturas ni los ventiladores.\n" +
            "3. Mantén el teléfono en la misma red Wi-Fi: el PC aparecerá aquí; introduce el código que muestra su pantalla.",
        "2. Avvia il MoniToolAgent.exe scaricato. Se Windows mostra «PC protetto da Windows», scegli «Ulteriori informazioni» → " +
            "«Esegui comunque». Quando chiede i diritti di amministratore, premi «Sì»: senza non si vedono temperature e ventole.\n" +
            "3. Tieni il telefono sulla stessa rete Wi-Fi: il PC comparirà qui, poi inserisci il codice mostrato sul suo schermo.",
        "2. Execute o MoniToolAgent.exe baixado. Se o Windows mostrar “O Windows protegeu o computador”, escolha “Mais informações” → " +
            "“Executar assim mesmo”. Quando pedir permissão de administrador, toque em “Sim”: sem ela não aparecem temperaturas nem ventoinhas.\n" +
            "3. Mantenha o telefone na mesma rede Wi-Fi: o PC aparecerá aqui; digite o código mostrado na tela dele.",
    )
    val enterIp get() = tr("Enter IP manually", "Ввести IP вручну", "Ввести IP вручную", "IP manuell eingeben",
        "Introducir IP manualmente", "Inserisci IP manualmente", "Digitar IP manualmente")
    /* ------------------------------------------------------------------ Pro */
    val proShort get() = tr("All sensors, several PCs, skins, trackpad and keyboard", "Усі датчики, кілька ПК, скіни, трекпад і клавіатура",
        "Все датчики, несколько ПК, скины, трекпад и клавиатура", "Alle Sensoren, mehrere PCs, Skins, Trackpad und Tastatur",
        "Todos los sensores, varios PC, skins, trackpad y teclado", "Tutti i sensori, più PC, skin, trackpad e tastiera",
        "Todos os sensores, vários PCs, skins, trackpad e teclado")
    val proActive get() = tr("Pro is active. Thank you!", "Pro активовано. Дякуємо!", "Pro активирован. Спасибо!", "Pro ist aktiv. Danke!",
        "Pro está activo. ¡Gracias!", "Pro è attivo. Grazie!", "O Pro está ativo. Obrigado!")
    val proOnce get() = tr("One purchase, yours forever:", "Одна покупка, назавжди:", "Одна покупка, навсегда:", "Einmal kaufen, für immer:",
        "Un solo pago, para siempre:", "Un solo acquisto, per sempre:", "Uma compra, para sempre:")
    val proFeatures: List<String> get() = listOf(
        tr("Trackpad, keyboard and hotkeys for the PC", "Трекпад, клавіатура й хоткеї для ПК", "Трекпад, клавиатура и хоткеи для ПК",
            "Trackpad, Tastatur und Hotkeys für den PC", "Trackpad, teclado y atajos para el PC", "Trackpad, tastiera e scorciatoie per il PC",
            "Trackpad, teclado e atalhos para o PC"),
        tr("Every sensor: fans, voltages, SSD…", "Усі датчики: вентилятори, напруги, SSD…", "Все датчики: вентиляторы, напряжения, SSD…",
            "Alle Sensoren: Lüfter, Spannungen, SSD…", "Todos los sensores: ventiladores, voltajes, SSD…", "Tutti i sensori: ventole, tensioni, SSD…",
            "Todos os sensores: ventoinhas, tensões, SSD…"),
        tr("Top processes", "Топ процесів", "Топ процессов", "Top-Prozesse", "Procesos principales", "Processi principali", "Principais processos"),
        tr("Several PCs", "Кілька ПК", "Несколько ПК", "Mehrere PCs", "Varios PC", "Più PC", "Vários PCs"),
        tr("All skins", "Усі скіни", "Все скины", "Alle Skins", "Todos los skins", "Tutte le skin", "Todas as skins"),
        tr("Background that follows the game", "Фон, що змінюється за грою", "Фон, который меняется под игру", "Hintergrund passend zum Spiel",
            "Fondo que sigue al juego", "Sfondo che segue il gioco", "Fundo que acompanha o jogo"),
        tr("Refresh 4 times a second", "Оновлення 4 рази на секунду", "Обновление 4 раза в секунду", "Aktualisierung 4-mal pro Sekunde",
            "Actualización 4 veces por segundo", "Aggiornamento 4 volte al secondo", "Atualização 4 vezes por segundo"),
    )
    val restoreHint get() = tr("Bought on another phone? Tap “Restore”.", "Купували на іншому телефоні? Натисніть «Відновити».",
        "Покупали на другом телефоне? Нажмите «Восстановить».", "Auf einem anderen Handy gekauft? Tippen Sie auf „Wiederherstellen“.",
        "¿Lo compraste en otro teléfono? Toca «Restaurar».", "Acquistato su un altro telefono? Tocca «Ripristina».",
        "Comprou em outro telefone? Toque em “Restaurar”.")
    fun buyFor(price: String) = tr("Buy for $price", "Купити за $price", "Купить за $price", "Für $price kaufen",
        "Comprar por $price", "Acquista a $price", "Comprar por $price")
    val buy get() = tr("Buy", "Купити", "Купить", "Kaufen", "Comprar", "Acquista", "Comprar")
    val restore get() = tr("Restore", "Відновити", "Восстановить", "Wiederherstellen", "Restaurar", "Ripristina", "Restaurar")
    val more get() = tr("More", "Докладніше", "Подробнее", "Mehr", "Más", "Altro", "Mais")
    val storeUnavailable get() = tr("Google Play is not answering yet. Try again in a minute.",
        "Google Play поки не відповідає. Спробуйте за хвилину.", "Google Play пока не отвечает. Попробуйте через минуту.",
        "Google Play antwortet noch nicht. Versuchen Sie es in einer Minute erneut.",
        "Google Play aún no responde. Inténtalo en un minuto.", "Google Play non risponde ancora. Riprova tra un minuto.",
        "O Google Play ainda não respondeu. Tente de novo em um minuto.")

    val tryDemo get() = tr("No PC nearby? Try the demo", "Немає ПК поруч? Спробуйте демо", "Нет ПК рядом? Попробуйте демо",
        "Kein PC in der Nähe? Demo ausprobieren", "¿Sin PC cerca? Prueba la demo", "Nessun PC vicino? Prova la demo",
        "Sem PC por perto? Experimente a demo")
    fun connectingTo(name: String) = tr("Connecting to $name", "Підключення до $name", "Подключение к $name", "Verbinden mit $name",
        "Conectar con $name", "Connessione a $name", "Conectar a $name")
    val connectByIp get() = tr("Connect by IP", "Підключення за IP", "Подключение по IP", "Per IP verbinden",
        "Conectar por IP", "Connetti tramite IP", "Conectar por IP")
    fun forgetQ(name: String) = tr("Forget $name?", "Забути $name?", "Забыть $name?", "$name vergessen?",
        "¿Olvidar $name?", "Dimenticare $name?", "Esquecer $name?")
    val forgetHint get() = tr("To connect again you will need a code from the PC.", "Щоб підключитися знову, знадобиться код з ПК.",
        "Чтобы подключиться снова, понадобится код с ПК.", "Für eine erneute Verbindung brauchen Sie einen Code vom PC.",
        "Para volver a conectar necesitarás un código del PC.", "Per riconnetterti servirà un codice dal PC.",
        "Para conectar de novo, você precisará de um código do PC.")
    val forget get() = tr("Forget", "Забути", "Забыть", "Vergessen", "Olvidar", "Dimentica", "Esquecer")
    val codePrompt get() = tr(
        "Enter the 6-digit code that MoniTool Agent shows on the PC (tray icon → “Connect phone”).",
        "Введіть 6-значний код, який показує MoniTool Agent на ПК (значок у треї → «Підключити телефон»).",
        "Введите 6-значный код, который показывает MoniTool Agent на ПК (значок в трее → «Подключить телефон»).",
        "Geben Sie den 6-stelligen Code ein, den MoniTool Agent auf dem PC zeigt (Tray-Symbol → „Telefon verbinden“).",
        "Introduce el código de 6 dígitos que muestra MoniTool Agent en el PC (icono de la bandeja → «Conectar teléfono»).",
        "Inserisci il codice a 6 cifre mostrato da MoniTool Agent sul PC (icona nella barra → «Collega telefono»).",
        "Digite o código de 6 dígitos que o MoniTool Agent mostra no PC (ícone na bandeja → “Conectar telefone”).",
    )
    val pcIpHint get() = tr("PC IP, e.g. 192.168.0.10", "IP ПК, напр. 192.168.0.10", "IP ПК, напр. 192.168.0.10", "IP des PCs, z. B. 192.168.0.10",
        "IP del PC, p. ej. 192.168.0.10", "IP del PC, es. 192.168.0.10", "IP do PC, ex. 192.168.0.10")
    val code get() = tr("Code", "Код", "Код", "Code", "Código", "Codice", "Código")
    val connect get() = tr("Connect", "Підключити", "Подключить", "Verbinden", "Conectar", "Connetti", "Conectar")
    val agentForWindows get() = tr("MoniTool Agent for Windows", "MoniTool Agent для Windows", "MoniTool Agent для Windows",
        "MoniTool Agent für Windows", "MoniTool Agent para Windows", "MoniTool Agent per Windows", "MoniTool Agent para Windows")
    val agentShareText get() = tr(
        "MoniTool Agent for Windows (open it on the computer and the file will download):",
        "MoniTool Agent для Windows (відкрийте на компʼютері, файл завантажиться):",
        "MoniTool Agent для Windows (откройте на компьютере, файл скачается):",
        "MoniTool Agent für Windows (auf dem Computer öffnen, die Datei wird heruntergeladen):",
        "MoniTool Agent para Windows (ábrelo en el ordenador y el archivo se descargará):",
        "MoniTool Agent per Windows (aprilo sul computer e il file verrà scaricato):",
        "MoniTool Agent para Windows (abra no computador e o arquivo será baixado):",
    )
    val agentForMac get() = tr("MoniTool Agent for Mac", "MoniTool Agent для Mac", "MoniTool Agent для Mac", "MoniTool Agent für Mac",
        "MoniTool Agent para Mac", "MoniTool Agent per Mac", "MoniTool Agent para Mac")
    val agentShareTextMac get() = tr(
        "MoniTool Agent for Mac (open it on the Mac, unzip and open MoniTool):",
        "MoniTool Agent для Mac (відкрийте на Маку, розпакуйте й відкрийте MoniTool):",
        "MoniTool Agent для Mac (откройте на Маке, распакуйте и откройте MoniTool):",
        "MoniTool Agent für Mac (auf dem Mac öffnen, entpacken und MoniTool öffnen):",
        "MoniTool Agent para Mac (ábrelo en el Mac, descomprímelo y abre MoniTool):",
        "MoniTool Agent per Mac (aprilo sul Mac, estrai l'archivio e apri MoniTool):",
        "MoniTool Agent para Mac (abra no Mac, descompacte e abra o MoniTool):",
    )
    val onMac get() = tr("Have a Mac?", "Маєте Мак?", "У вас Мак?", "Sie haben einen Mac?", "¿Tienes un Mac?", "Hai un Mac?", "Tem um Mac?")
    val macSteps get() = tr(
        "Send yourself the Mac version, unzip it and open MoniTool. The first time macOS says it cannot check the developer: " +
            "System Settings → Privacy & Security → “Open Anyway”.",
        "Надішліть собі версію для Мака, розпакуйте й відкрийте MoniTool. Уперше macOS скаже, що не може перевірити розробника: " +
            "Системні параметри → Конфіденційність і безпека → «Усе одно відкрити».",
        "Отправьте себе версию для Мака, распакуйте и откройте MoniTool. В первый раз macOS скажет, что не может проверить разработчика: " +
            "Системные настройки → Конфиденциальность и безопасность → «Всё равно открыть».",
        "Senden Sie sich die Mac-Version, entpacken Sie sie und öffnen Sie MoniTool. Beim ersten Mal meldet macOS, dass der Entwickler nicht geprüft werden kann: " +
            "Systemeinstellungen → Datenschutz & Sicherheit → „Dennoch öffnen“.",
        "Envíate la versión para Mac, descomprímela y abre MoniTool. La primera vez macOS dirá que no puede verificar al desarrollador: " +
            "Ajustes del Sistema → Privacidad y seguridad → «Abrir igualmente».",
        "Invia a te stesso la versione per Mac, estrai l'archivio e apri MoniTool. La prima volta macOS dirà che non può verificare lo sviluppatore: " +
            "Impostazioni di Sistema → Privacy e sicurezza → «Apri comunque».",
        "Envie para você a versão para Mac, descompacte e abra o MoniTool. Na primeira vez o macOS dirá que não pode verificar o desenvolvedor: " +
            "Ajustes do Sistema → Privacidade e Segurança → “Abrir Mesmo Assim”.",
    )
    val linkForMac get() = tr("Send link for Mac", "Надіслати посилання для Мака", "Отправить ссылку для Мака", "Link für Mac senden",
        "Enviar enlace para Mac", "Invia link per Mac", "Enviar link para Mac")
    val sendLinkToPc get() = tr("Send the link to your PC", "Надіслати посилання на ПК", "Отправить ссылку на ПК", "Link an den PC senden",
        "Enviar el enlace al PC", "Invia il link al PC", "Enviar o link para o PC")
    val linkCopied get() = tr("Link copied", "Посилання скопійовано", "Ссылка скопирована", "Link kopiert", "Enlace copiado", "Link copiato", "Link copiado")

    /* ------------------------------------------------------------------ connection state */
    val wrongCode get() = tr("Wrong code", "Неправильний код", "Неверный код", "Falscher Code", "Código incorrecto", "Codice errato", "Código incorreto")
    val pcForgotPhone get() = tr(
        "The PC no longer recognizes this phone. Connect again with a code.",
        "ПК більше не впізнає цей телефон. Підключіться заново з кодом.",
        "ПК больше не узнаёт этот телефон. Подключитесь заново с кодом.",
        "Der PC erkennt dieses Telefon nicht mehr. Bitte mit einem Code neu verbinden.",
        "El PC ya no reconoce este teléfono. Vuelve a conectar con un código.",
        "Il PC non riconosce più questo telefono. Ricollegati con un codice.",
        "O PC não reconhece mais este telefone. Conecte de novo com um código.",
    )
    val connectionLost get() = tr("Connection lost, reconnecting…", "Зʼєднання втрачено, перепідключення…", "Соединение потеряно, переподключение…",
        "Verbindung verloren, verbinde neu…", "Conexión perdida, reconectando…", "Connessione persa, riconnessione…", "Conexão perdida, reconectando…")
    fun cannotConnect(why: String) = tr("Cannot connect to the PC ($why)", "Не вдається підключитися до ПК ($why)",
        "Не удаётся подключиться к ПК ($why)", "Keine Verbindung zum PC ($why)", "No se puede conectar con el PC ($why)",
        "Impossibile connettersi al PC ($why)", "Não foi possível conectar ao PC ($why)")
    fun connectingToDots(name: String) = tr("Connecting to $name…", "Підключення до $name…", "Подключение к $name…",
        "Verbinde mit $name…", "Conectando con $name…", "Connessione a $name…", "Conectando a $name…")
    val notConnected get() = tr("Not connected", "Не підключено", "Не подключено", "Nicht verbunden", "Sin conexión", "Non connesso", "Não conectado")

    /* ------------------------------------------------------------------ home */
    val addWidgetPill get() = tr("＋ Widget", "＋ Віджет", "＋ Виджет", "＋ Widget", "＋ Widget", "＋ Widget", "＋ Widget")
    val addPagePill get() = tr("＋ Page", "＋ Стіл", "＋ Стол", "＋ Seite", "＋ Página", "＋ Pagina", "＋ Página")
    val removePagePill get() = tr("− Page", "− Стіл", "− Стол", "− Seite", "− Página", "− Pagina", "− Página")
    val done get() = tr("Done", "Готово", "Готово", "Fertig", "Listo", "Fatto", "Pronto")
    val edit get() = tr("Edit", "Редагувати", "Изменить", "Bearbeiten", "Editar", "Modifica", "Editar")
    val sensors get() = tr("Sensors", "Датчики", "Датчики", "Sensoren", "Sensores", "Sensori", "Sensores")
    val otherPc get() = tr("Other PC", "Інший ПК", "Другой ПК", "Anderer PC", "Otro PC", "Altro PC", "Outro PC")
    val deletePageQ get() = tr("Delete this page?", "Видалити цей стіл?", "Удалить этот стол?", "Diese Seite löschen?",
        "¿Eliminar esta página?", "Eliminare questa pagina?", "Excluir esta página?")
    fun deletePageHint(n: Int) = tr("Its widgets will go with it: $n.", "Разом з ним зникнуть його віджети: $n.",
        "Вместе с ним исчезнут его виджеты: $n.", "Ihre Widgets verschwinden mit: $n.", "Sus widgets también se eliminarán: $n.",
        "Anche i suoi widget verranno rimossi: $n.", "Os widgets dela também serão removidos: $n.")
    val delete get() = tr("Delete", "Видалити", "Удалить", "Löschen", "Eliminar", "Elimina", "Excluir")
    val emptyPageEditing get() = tr("Empty page. Tap “＋ Widget” at the top.", "Порожній стіл. Натисніть «＋ Віджет» угорі.",
        "Пустой стол. Нажмите «＋ Виджет» вверху.", "Leere Seite. Tippen Sie oben auf „＋ Widget“.",
        "Página vacía. Pulsa «＋ Widget» arriba.", "Pagina vuota. Tocca «＋ Widget» in alto.", "Página vazia. Toque em “＋ Widget” no topo.")
    val emptyPage get() = tr("Empty page.\nHold your finger to add widgets.", "Порожній стіл.\nУтримуйте палець, щоб додати віджети.",
        "Пустой стол.\nУдерживайте палец, чтобы добавить виджеты.", "Leere Seite.\nFinger gedrückt halten, um Widgets hinzuzufügen.",
        "Página vacía.\nMantén pulsado para añadir widgets.", "Pagina vuota.\nTieni premuto per aggiungere widget.",
        "Página vazia.\nMantenha o dedo pressionado para adicionar widgets.")
    val addWidget get() = tr("Add widget", "Додати віджет", "Добавить виджет", "Widget hinzufügen", "Añadir widget", "Aggiungi widget", "Adicionar widget")
    fun from(span: String) = tr("from $span", "від $span", "от $span", "ab $span", "desde $span", "da $span", "a partir de $span")

    /* ------------------------------------------------------------------ widgets */
    val noPins get() = tr("No pinned apps on the PC taskbar", "На панелі задач ПК немає закріплених програм",
        "На панели задач ПК нет закреплённых программ", "Keine angehefteten Apps in der Taskleiste des PCs",
        "No hay apps ancladas en la barra de tareas del PC", "Nessuna app aggiunta alla barra delle applicazioni del PC",
        "Nenhum app fixado na barra de tarefas do PC")
    val stopwatch get() = tr("Stopwatch", "Секундомір", "Секундомер", "Stoppuhr", "Cronómetro", "Cronometro", "Cronômetro")
    fun cpuCores(n: Int) = tr("CPU cores · $n", "Ядра CPU · $n", "Ядра CPU · $n", "CPU-Kerne · $n", "Núcleos de CPU · $n", "Core CPU · $n", "Núcleos da CPU · $n")
    val max get() = tr("max ", "макс. ", "макс. ", "max. ", "máx. ", "max ", "máx. ")
    val disks get() = tr("Disks", "Диски", "Диски", "Laufwerke", "Discos", "Dischi", "Discos")
    val free get() = tr("free", "вільно", "свободно", "frei", "libre", "libero", "livre")
    val processes get() = tr("Processes", "Процеси", "Процессы", "Prozesse", "Procesos", "Processi", "Processos")
    val total get() = tr("total", "усього", "всего", "gesamt", "en total", "in totale", "no total")
    val fans get() = tr("Fans", "Вентилятори", "Вентиляторы", "Lüfter", "Ventiladores", "Ventole", "Ventoinhas")
    val fansNeedAdmin get() = tr(
        "Administrator rights needed: on the PC, MoniTool tray icon → “Restart as administrator”",
        "Потрібні права адміністратора: на ПК у треї MoniTool → «Перезапустити від адміністратора»",
        "Нужны права администратора: на ПК в трее MoniTool → «Перезапустить от администратора»",
        "Administratorrechte nötig: am PC MoniTool-Tray-Symbol → „Als Administrator neu starten“",
        "Se necesitan permisos de administrador: en el PC, icono de MoniTool en la bandeja → «Reiniciar como administrador»",
        "Servono i diritti di amministratore: sul PC, icona di MoniTool nella barra → «Riavvia come amministratore»",
        "É preciso permissão de administrador: no PC, ícone do MoniTool na bandeja → “Reiniciar como administrador”",
    )
    val noFans get() = tr("This PC does not report fan speeds", "Цей ПК не повідомляє оберти вентиляторів",
        "Этот ПК не сообщает обороты вентиляторов", "Dieser PC meldet keine Lüfterdrehzahlen", "Este PC no informa la velocidad de los ventiladores",
        "Questo PC non comunica la velocità delle ventole", "Este PC não informa a rotação das ventoinhas")
    fun ping(target: String) = tr("Ping $target", "Пінг $target", "Пинг $target", "Ping $target", "Ping $target", "Ping $target", "Ping $target").trim()
    fun toPc(v: Double) = tr("to PC ", "до ПК ", "до ПК ", "zum PC ", "al PC ", "al PC ", "até o PC ") + msValue(v)
    fun jitter(v: Double) = tr("jitter", "джитер", "джиттер", "Jitter", "jitter", "jitter", "jitter") + " ±%.0f".format(v)
    fun loss(v: Double) = tr("loss", "втрати", "потери", "Verlust", "pérdida", "perdita", "perda") + " %.0f%%".format(v)
    val uptimeLabel get() = tr("Uptime", "Аптайм", "Аптайм", "Laufzeit", "Tiempo activo", "Uptime", "Tempo ligado")
    val procsThreads get() = tr("Processes · threads", "Процеси · потоки", "Процессы · потоки", "Prozesse · Threads", "Procesos · hilos", "Processi · thread", "Processos · threads")
    val agentNoAdmin get() = tr("agent without admin rights", "агент без прав адміністратора", "агент без прав администратора",
        "Agent ohne Administratorrechte", "agente sin permisos de administrador", "agente senza diritti di amministratore", "agente sem permissão de administrador")
    val pc get() = tr("PC", "ПК", "ПК", "PC", "PC", "PC", "PC")
    val phoneShort get() = tr("Ph", "Тел", "Тел", "Tel", "Tel", "Tel", "Cel")
    val onPc get() = tr("On the PC", "На ПК", "На ПК", "Am PC", "En el PC", "Sul PC", "No PC")
    val game get() = tr("Game", "Гра", "Игра", "Spiel", "Juego", "Gioco", "Jogo")
    val fullScreen get() = tr("Full screen", "На весь екран", "На весь экран", "Vollbild", "Pantalla completa", "Schermo intero", "Tela cheia")
    val open get() = tr("Open", "Відкрито", "Открыто", "Geöffnet", "Abierto", "Aperto", "Aberto")
    val desktop get() = tr("Desktop", "Робочий стіл", "Рабочий стол", "Desktop", "Escritorio", "Desktop", "Área de trabalho")

    /* ------------------------------------------------------------------ classic dashboard */
    val internet get() = tr("Internet", "Інтернет", "Интернет", "Internet", "Internet", "Internet", "Internet")
    val toPcLabel get() = tr("To PC", "До ПК", "До ПК", "Zum PC", "Al PC", "Al PC", "Até o PC")
    val temperatures get() = tr("Temperatures", "Температури", "Температуры", "Temperaturen", "Temperaturas", "Temperature", "Temperaturas")
    val runAgentAsAdmin get() = tr("run the agent as admin", "запустіть агент від адміна", "запустите агент от админа",
        "Agent als Admin starten", "ejecuta el agente como admin", "avvia l'agente come admin", "execute o agente como admin")
    val fan get() = tr("Fan", "Вентилятор", "Вентилятор", "Lüfter", "Ventilador", "Ventola", "Ventoinha")
    val disk get() = tr("Disk ", "Диск ", "Диск ", "Laufwerk ", "Disco ", "Disco ", "Disco ")
    fun ofGb(v: String) = tr("of $v GB", "з $v GB", "из $v GB", "von $v GB", "de $v GB", "di $v GB", "de $v GB")
    val network get() = tr("Network", "Мережа", "Сеть", "Netzwerk", "Red", "Rete", "Rede")

    /* ------------------------------------------------------------------ remote */
    val waitingForPc get() = tr("Waiting for the PC…", "Чекаю на ПК…", "Жду ПК…", "Warte auf den PC…", "Esperando al PC…", "In attesa del PC…", "Aguardando o PC…")
    val controlOff get() = tr(
        "Control is turned off on the PC:\ntray → “Allow control from phone”",
        "Керування вимкнено на ПК:\nтрей → «Дозволити керування з телефона»",
        "Управление выключено на ПК:\nтрей → «Разрешить управление с телефона»",
        "Steuerung ist am PC ausgeschaltet:\nTray → „Steuerung vom Telefon erlauben“",
        "El control está desactivado en el PC:\nbandeja → «Permitir control desde el teléfono»",
        "Il controllo è disattivato sul PC:\nbarra → «Consenti controllo dal telefono»",
        "O controle está desativado no PC:\nbandeja → “Permitir controle pelo telefone”",
    )
    val nowPlaying get() = tr("Now playing", "Зараз грає", "Сейчас играет", "Läuft gerade", "Reproduciendo", "In riproduzione", "Tocando agora")
    val nothingPlaying get() = tr("Nothing is playing", "Нічого не грає", "Ничего не играет", "Es läuft nichts", "No se reproduce nada", "Niente in riproduzione", "Nada tocando")
    val pcVolume get() = tr("PC volume", "Гучність ПК", "Громкость ПК", "PC-Lautstärke", "Volumen del PC", "Volume del PC", "Volume do PC")
    val muted get() = tr("sound off", "звук вимкнено", "звук выключен", "Ton aus", "sonido silenciado", "audio disattivato", "som desligado")
    val volumeKeysToo get() = tr("the phone's volume keys work too", "кнопки гучності телефона теж працюють", "кнопки громкости телефона тоже работают",
        "die Lautstärketasten des Telefons funktionieren auch", "los botones de volumen del teléfono también funcionan",
        "funzionano anche i tasti del volume del telefono", "os botões de volume do telefone também funcionam")
    val taskbarApps get() = tr("Taskbar apps", "Програми з панелі задач", "Программы с панели задач", "Apps aus der Taskleiste",
        "Apps de la barra de tareas", "App della barra delle applicazioni", "Apps da barra de tarefas")
    val trackpad get() = tr("Trackpad", "Тачпад", "Тачпад", "Touchpad", "Panel táctil", "Touchpad", "Touchpad")
    val dragging get() = tr("dragging…", "перетягування…", "перетаскивание…", "ziehen…", "arrastrando…", "trascinamento…", "arrastando…")
    val trackpadHint get() = tr("tap — click · two fingers — menu / scroll", "дотик — клік · два пальці — меню / прокрутка",
        "касание — клик · два пальца — меню / прокрутка", "Tippen — Klick · zwei Finger — Menü / Scrollen",
        "toque — clic · dos dedos — menú / desplazar", "tocco — clic · due dita — menu / scorrimento",
        "toque — clique · dois dedos — menu / rolar")
    val left get() = tr("Left", "Лівий", "Левый", "Links", "Izq.", "Sinistro", "Esquerdo")
    val right get() = tr("Right", "Правий", "Правый", "Rechts", "Der.", "Destro", "Direito")
    val keyboard get() = tr("Keyboard", "Клавіатура", "Клавиатура", "Tastatur", "Teclado", "Tastiera", "Teclado")
    val typeOnPc get() = tr("Type on the PC…", "Надрукувати на ПК…", "Напечатать на ПК…", "Auf dem PC tippen…", "Escribir en el PC…", "Scrivi sul PC…", "Digitar no PC…")
    val hotkeys get() = tr("Hotkeys", "Гарячі клавіші", "Горячие клавиши", "Tastenkürzel", "Atajos de teclado", "Scorciatoie", "Atalhos")
    /** Label → keys sent to the PC. */
    val hotkeyList: List<Pair<String, String>> get() = listOf(
        desktop to "win+d",
        "Alt+Tab" to "alt+tab",
        tr("Close", "Закрити", "Закрыть", "Schließen", "Cerrar", "Chiudi", "Fechar") to "alt+f4",
        tr("Screenshot", "Скріншот", "Скриншот", "Screenshot", "Captura", "Screenshot", "Captura") to "win+shift+s",
        tr("Task Manager", "Диспетчер", "Диспетчер", "Task-Manager", "Administrador", "Gestione attività", "Gerenciador") to "ctrl+shift+esc",
        copy to "ctrl+c",
        tr("Paste", "Вставити", "Вставить", "Einfügen", "Pegar", "Incolla", "Colar") to "ctrl+v",
        tr("Undo", "Скасувати", "Отменить", "Rückgängig", "Deshacer", "Annulla", "Desfazer") to "ctrl+z",
        "Esc" to "esc",
        tr("Space", "Пробіл", "Пробел", "Leertaste", "Espacio", "Spazio", "Espaço") to "space",
        "F11" to "f11", "←" to "left", "→" to "right", "↑" to "up", "↓" to "down",
    )
    val power get() = tr("Power", "Живлення", "Питание", "Energie", "Energía", "Alimentazione", "Energia")
    val holdForSleep get() = tr("sleep and shutdown — hold", "сон і вимкнення — утримуйте", "сон и выключение — удерживайте",
        "Standby und Herunterfahren — halten", "suspender y apagar — mantén pulsado", "sospensione e spegnimento — tieni premuto",
        "suspender e desligar — mantenha pressionado")
    /** Power action key → (full label, short label). */
    fun powerLabel(key: String): Pair<String, String> = when (key) {
        "lock" -> tr("Lock", "Заблокувати", "Заблокировать", "Sperren", "Bloquear", "Blocca", "Bloquear") to
            tr("Lock", "Блок", "Блок", "Sperre", "Bloq.", "Blocca", "Bloq.")
        "screen" -> tr("Screen off", "Вимкнути екран", "Выключить экран", "Bildschirm aus", "Apagar pantalla", "Spegni schermo", "Desligar tela") to
            tr("Screen", "Екран", "Экран", "Bildsch.", "Pantalla", "Schermo", "Tela")
        "sleep" -> tr("Sleep", "Сон", "Сон", "Standby", "Suspender", "Sospendi", "Suspender").let { it to it.take(7) }
        "restart" -> tr("Restart", "Перезапуск", "Перезагрузка", "Neustart", "Reiniciar", "Riavvia", "Reiniciar") to
            tr("Restart", "Рестарт", "Рестарт", "Neustart", "Reinic.", "Riavvia", "Reinic.")
        else -> tr("Shut down", "Вимкнути", "Выключить", "Herunterfahren", "Apagar", "Spegni", "Desligar") to
            tr("Off", "Вимк.", "Выкл.", "Aus", "Apagar", "Spegni", "Deslig.")
    }

    /* ------------------------------------------------------------------ sensors */
    val allSensors get() = tr("All sensors", "Усі датчики", "Все датчики", "Alle Sensoren", "Todos los sensores", "Tutti i sensori", "Todos os sensores")
    val sensorsPro get() = tr("The full sensor list is available in MoniTool Pro.", "Повний список датчиків доступний у MoniTool Pro.",
        "Полный список датчиков доступен в MoniTool Pro.", "Die vollständige Sensorliste gibt es in MoniTool Pro.",
        "La lista completa de sensores está disponible en MoniTool Pro.", "L'elenco completo dei sensori è disponibile in MoniTool Pro.",
        "A lista completa de sensores está disponível no MoniTool Pro.")
    val waitingForData get() = tr("Waiting for data from the PC…", "Чекаю на дані від ПК…", "Жду данные от ПК…", "Warte auf Daten vom PC…",
        "Esperando datos del PC…", "In attesa dei dati dal PC…", "Aguardando dados do PC…")
    val topProcesses get() = tr("Top processes", "Топ процесів", "Топ процессов", "Top-Prozesse", "Procesos principales", "Processi principali", "Principais processos")
    /** LibreHardwareMonitor sensor type → group heading; unknown types are shown as they come. */
    fun sensorType(type: String): String = when (type) {
        "Temperature" -> temperatures
        "Load" -> tr("Load", "Навантаження", "Нагрузка", "Auslastung", "Carga", "Carico", "Carga")
        "Clock" -> tr("Clocks", "Частоти", "Частоты", "Takt", "Frecuencias", "Frequenze", "Frequências")
        "Power" -> tr("Power", "Потужність", "Мощность", "Leistung", "Potencia", "Potenza", "Potência")
        "Voltage" -> tr("Voltages", "Напруги", "Напряжения", "Spannungen", "Voltajes", "Tensioni", "Tensões")
        "Fan" -> fans
        "Control" -> tr("Fan control", "Керування вентиляторами", "Управление вентиляторами", "Lüftersteuerung", "Control de ventiladores", "Controllo ventole", "Controle das ventoinhas")
        "SmallData" -> tr("Memory", "Памʼять", "Память", "Speicher", "Memoria", "Memoria", "Memória")
        "Data" -> tr("Data", "Дані", "Данные", "Daten", "Datos", "Dati", "Dados")
        "Throughput" -> tr("Throughput", "Швидкість", "Скорость", "Durchsatz", "Velocidad", "Velocità", "Velocidade")
        "Current" -> tr("Current", "Струм", "Ток", "Strom", "Corriente", "Corrente", "Corrente")
        "Level" -> tr("Level", "Рівень", "Уровень", "Pegel", "Nivel", "Livello", "Nível")
        "Frequency" -> tr("Frequency", "Частота", "Частота", "Frequenz", "Frecuencia", "Frequenza", "Frequência")
        "Energy" -> tr("Energy", "Енергія", "Энергия", "Energie", "Energía", "Energia", "Energia")
        "Factor" -> tr("Factor", "Коефіцієнт", "Коэффициент", "Faktor", "Factor", "Fattore", "Fator")
        "Flow" -> tr("Flow", "Потік", "Поток", "Durchfluss", "Flujo", "Flusso", "Fluxo")
        "TimeSpan" -> tr("Time", "Час", "Время", "Zeit", "Tiempo", "Tempo", "Tempo")
        else -> type
    }

    /* ------------------------------------------------------------------ burn-in */
    val screenCare get() = tr("Screen burn-in protection", "Захист екрана від вигоряння", "Защита экрана от выгорания",
        "Einbrennschutz für den Bildschirm", "Protección contra quemado de pantalla", "Protezione dello schermo dal burn-in",
        "Proteção contra burn-in da tela")
    val pixelShift get() = tr("Shift the picture a little every minute", "Зсувати зображення щохвилини на кілька пікселів",
        "Сдвигать изображение каждую минуту на несколько пикселей", "Bild jede Minute um ein paar Pixel verschieben",
        "Mover la imagen unos píxeles cada minuto", "Spostare l'immagine di qualche pixel ogni minuto",
        "Mover a imagem alguns pixels a cada minuto")
    val dimAfter get() = tr("Dim when not touched for", "Затемнювати, якщо не торкатися", "Затемнять, если не касаться",
        "Abdunkeln ohne Berührung nach", "Atenuar si no se toca durante", "Oscura se non viene toccato per",
        "Escurecer se não for tocado por")
    val never get() = tr("Never", "Ніколи", "Никогда", "Nie", "Nunca", "Mai", "Nunca")
    fun minutes(n: Int) = "$n " + tr("min", "хв", "мин", "Min.", "min", "min", "min")
    val dimHint get() = tr(
        "Matters for OLED screens that show the same picture for hours. A touch wakes the screen and presses nothing.",
        "Важливо для OLED-екранів, які годинами показують ту саму картинку. Дотик будить екран і нічого не натискає.",
        "Важно для OLED-экранов, которые часами показывают одну картинку. Касание будит экран и ничего не нажимает.",
        "Wichtig für OLED-Bildschirme, die stundenlang dasselbe Bild zeigen. Eine Berührung weckt den Bildschirm und löst nichts aus.",
        "Importante en pantallas OLED que muestran la misma imagen durante horas. Un toque despierta la pantalla y no pulsa nada.",
        "Importante per gli schermi OLED che mostrano la stessa immagine per ore. Un tocco riattiva lo schermo e non preme nulla.",
        "Importante para telas OLED que mostram a mesma imagem por horas. Um toque acorda a tela e não aciona nada.",
    )

    /* ------------------------------------------------------------------ settings */
    val language get() = tr("Language", "Мова", "Язык", "Sprache", "Idioma", "Lingua", "Idioma")
    val systemLanguage get() = tr("As on the phone", "Як у телефоні", "Как в телефоне", "Wie am Telefon", "Como en el teléfono", "Come sul telefono", "Como no telefone")
    val skinDesign get() = tr("Gauge design", "Дизайн показників", "Дизайн показателей", "Design der Anzeigen", "Diseño de los indicadores", "Stile degli indicatori", "Design dos indicadores")
    val background get() = tr("Background", "Фон", "Фон", "Hintergrund", "Fondo", "Sfondo", "Fundo")
    val change get() = tr("Change", "Змінити", "Изменить", "Ändern", "Cambiar", "Cambia", "Alterar")
    val blur get() = tr("Blur", "Розмиття", "Размытие", "Unschärfe", "Desenfoque", "Sfocatura", "Desfoque")
    val dim get() = tr("Dimming", "Затемнення", "Затемнение", "Abdunkeln", "Oscurecer", "Oscuramento", "Escurecer")
    val refreshRate get() = tr("Refresh rate", "Частота оновлення", "Частота обновления", "Aktualisierungsrate", "Frecuencia de actualización", "Frequenza di aggiornamento", "Taxa de atualização")
    val fastInPro get() = tr("250 and 500 ms — in Pro", "250 і 500 мс — у Pro", "250 и 500 мс — в Pro", "250 und 500 ms — in Pro",
        "250 y 500 ms — en Pro", "250 e 500 ms — in Pro", "250 e 500 ms — no Pro")
    val keepScreenOn get() = tr("Keep the screen on on the dashboard", "Не вимикати екран на дашборді", "Не выключать экран на дашборде",
        "Bildschirm im Dashboard anlassen", "Mantener la pantalla encendida en el panel", "Schermo sempre acceso nella dashboard",
        "Manter a tela ligada no painel")
    val fahrenheit get() = tr("Temperature in °F", "Температура у °F", "Температура в °F", "Temperatur in °F", "Temperatura en °F", "Temperatura in °F", "Temperatura em °F")
    val autoConnect get() = tr("Auto-connect to the last PC", "Автопідключення до останнього ПК", "Автоподключение к последнему ПК",
        "Automatisch mit dem letzten PC verbinden", "Conectar automáticamente al último PC", "Connessione automatica all'ultimo PC",
        "Conectar automaticamente ao último PC")
    val checking get() = tr("Checking…", "Перевіряю…", "Проверяю…", "Prüfe…", "Comprobando…", "Verifica…", "Verificando…")
    val checkUpdates get() = tr("Check for updates", "Перевірити оновлення", "Проверить обновления", "Nach Updates suchen",
        "Buscar actualizaciones", "Cerca aggiornamenti", "Verificar atualizações")
    val notifyUpdates get() = tr("Tell me about new versions", "Повідомляти про нові версії", "Сообщать о новых версиях",
        "Über neue Versionen informieren", "Avisarme de nuevas versiones", "Avvisami delle nuove versioni", "Avisar sobre novas versões")
    val privacy get() = tr(
        "Readings and control travel only between the phone and your PC on the local network.",
        "Показники й керування передаються лише між телефоном і вашим ПК у локальній мережі.",
        "Показатели и управление передаются только между телефоном и вашим ПК в локальной сети.",
        "Messwerte und Steuerung laufen nur zwischen dem Telefon und Ihrem PC im lokalen Netzwerk.",
        "Las lecturas y el control solo viajan entre el teléfono y tu PC en la red local.",
        "Letture e controlli passano solo tra il telefono e il tuo PC nella rete locale.",
        "As leituras e o controle trafegam apenas entre o telefone e o seu PC na rede local.",
    )
    val privacyGithub get() = tr(
        " The app goes to the internet only to ask GitHub about a new version (can be turned off above).",
        " В інтернет додаток звертається тільки до GitHub, щоб дізнатися про нову версію (можна вимкнути вище).",
        " В интернет приложение обращается только к GitHub, чтобы узнать о новой версии (можно выключить выше).",
        " Ins Internet geht die App nur, um bei GitHub nach einer neuen Version zu fragen (oben abschaltbar).",
        " La app solo se conecta a internet para preguntar a GitHub por una nueva versión (se puede desactivar arriba).",
        " L'app accede a internet solo per chiedere a GitHub se c'è una nuova versione (disattivabile qui sopra).",
        " O app só acessa a internet para perguntar ao GitHub se há uma nova versão (dá para desativar acima).",
    )
    fun bgTitle(m: BgMode) = when (m) {
        BgMode.SKIN -> tr("Skin style", "Стиль скіна", "Стиль скина", "Skin-Stil", "Estilo del skin", "Stile della skin", "Estilo da skin")
        BgMode.CUSTOM -> tr("My picture", "Своя картинка", "Своя картинка", "Eigenes Bild", "Mi imagen", "Immagine personale", "Minha imagem")
        BgMode.PC_WALLPAPER -> tr("Same as the PC", "Як на ПК", "Как на ПК", "Wie am PC", "Como en el PC", "Come sul PC", "Igual ao PC")
        BgMode.GAME -> tr("Match the game", "Під гру", "Под игру", "Passend zum Spiel", "Según el juego", "In base al gioco", "Conforme o jogo")
        BgMode.FULLSCREEN -> tr("Match the full-screen app", "Під повноекранну програму", "Под полноэкранную программу", "Passend zur Vollbild-App",
            "Según la app a pantalla completa", "In base all'app a schermo intero", "Conforme o app em tela cheia")
    }
    fun bgHint(m: BgMode) = when (m) {
        BgMode.SKIN -> tr("A background drawn for the chosen skin", "Фон, намальований для вибраного скіна", "Фон, нарисованный для выбранного скина",
            "Ein für den gewählten Skin gezeichneter Hintergrund", "Un fondo dibujado para el skin elegido", "Uno sfondo disegnato per la skin scelta",
            "Um fundo desenhado para a skin escolhida")
        BgMode.CUSTOM -> tr("Any photo from the phone", "Будь-яке фото з телефона", "Любое фото с телефона", "Ein beliebiges Foto vom Telefon",
            "Cualquier foto del teléfono", "Qualsiasi foto dal telefono", "Qualquer foto do telefone")
        BgMode.PC_WALLPAPER -> tr("The desktop wallpaper; changes along with it", "Шпалери робочого столу; змінюються разом з ними",
            "Обои рабочего стола; меняются вместе с ними", "Das Desktop-Hintergrundbild; wechselt mit ihm",
            "El fondo de escritorio; cambia junto con él", "Lo sfondo del desktop; cambia insieme a esso",
            "O papel de parede da área de trabalho; muda junto com ele")
        BgMode.GAME -> tr("Art of the game you are playing; otherwise the PC wallpaper", "Арт гри, у яку ви граєте; інакше шпалери ПК",
            "Арт игры, в которую вы играете; иначе обои ПК", "Artwork des Spiels, das Sie spielen; sonst das PC-Hintergrundbild",
            "Arte del juego al que juegas; si no, el fondo del PC", "Artwork del gioco a cui stai giocando; altrimenti lo sfondo del PC",
            "Arte do jogo que você está jogando; senão, o papel de parede do PC")
        BgMode.FULLSCREEN -> tr("A game or any full-screen app; otherwise the PC wallpaper", "Гра або будь-яка програма на весь екран; інакше шпалери ПК",
            "Игра или любая программа на весь экран; иначе обои ПК", "Ein Spiel oder eine beliebige Vollbild-App; sonst das PC-Hintergrundbild",
            "Un juego o cualquier app a pantalla completa; si no, el fondo del PC", "Un gioco o qualsiasi app a schermo intero; altrimenti lo sfondo del PC",
            "Um jogo ou qualquer app em tela cheia; senão, o papel de parede do PC")
    }
    fun skinTitle(id: SkinId) = when (id) {
        SkinId.GLASS -> tr("Liquid glass", "Рідке скло", "Жидкое стекло", "Flüssigglas", "Cristal líquido", "Vetro liquido", "Vidro líquido")
        SkinId.CYBER -> tr("Cyberpunk", "Кіберпанк", "Киберпанк", "Cyberpunk", "Cyberpunk", "Cyberpunk", "Cyberpunk")
        SkinId.STEAM -> tr("Steampunk", "Стімпанк", "Стимпанк", "Steampunk", "Steampunk", "Steampunk", "Steampunk")
        SkinId.PIXEL -> tr("Pixel anime", "Піксель-аніме", "Пиксель-аниме", "Pixel-Anime", "Anime pixelado", "Anime pixel", "Anime em pixels")
        SkinId.RETRO -> tr("Retro 60s", "Ретро 60-х", "Ретро 60-х", "Retro 60er", "Retro años 60", "Retrò anni '60", "Retrô anos 60")
    }

    /* ------------------------------------------------------------------ updates */
    val newVersion get() = tr("A new version is available", "Доступна нова версія", "Доступна новая версия", "Eine neue Version ist verfügbar",
        "Hay una nueva versión", "È disponibile una nuova versione", "Nova versão disponível")
    fun downloading(pct: Int, mbTotal: Long) = tr("Downloading $pct% of $mbTotal MB", "Завантаження $pct% з $mbTotal МБ",
        "Загрузка $pct% из $mbTotal МБ", "Download $pct% von $mbTotal MB", "Descargando $pct% de $mbTotal MB",
        "Download $pct% di $mbTotal MB", "Baixando $pct% de $mbTotal MB")
    val downloaded get() = tr(
        "Downloaded. Confirm the installation in the Android window: settings and PCs will be kept.",
        "Завантажено. Підтвердіть встановлення у вікні Android: налаштування й ПК збережуться.",
        "Загружено. Подтвердите установку в окне Android: настройки и ПК сохранятся.",
        "Heruntergeladen. Bestätigen Sie die Installation im Android-Fenster: Einstellungen und PCs bleiben erhalten.",
        "Descargado. Confirma la instalación en la ventana de Android: los ajustes y los PC se conservan.",
        "Scaricato. Conferma l'installazione nella finestra di Android: impostazioni e PC verranno mantenuti.",
        "Baixado. Confirme a instalação na janela do Android: as configurações e os PCs serão mantidos.",
    )
    fun mbFromGithub(mbTotal: Long) = "$mbTotal $mb " + tr("from GitHub", "з GitHub", "с GitHub", "von GitHub", "de GitHub", "da GitHub", "do GitHub")
    val install get() = tr("Install", "Встановити", "Установить", "Installieren", "Instalar", "Installa", "Instalar")
    val tryAgain get() = tr("Try again", "Ще раз", "Ещё раз", "Erneut", "Reintentar", "Riprova", "Tentar de novo")
    val update get() = tr("Update", "Оновити", "Обновить", "Aktualisieren", "Actualizar", "Aggiorna", "Atualizar")
    val later get() = tr("Later", "Пізніше", "Позже", "Später", "Más tarde", "Più tardi", "Depois")
    val noGithub get() = tr("Could not check: no connection to GitHub", "Не вдалося перевірити: немає звʼязку з GitHub",
        "Не удалось проверить: нет связи с GitHub", "Prüfung fehlgeschlagen: keine Verbindung zu GitHub",
        "No se pudo comprobar: sin conexión con GitHub", "Impossibile verificare: nessuna connessione a GitHub",
        "Não foi possível verificar: sem conexão com o GitHub")
    fun upToDate(v: String) = tr("You have the latest version $v", "У вас остання версія $v", "У вас последняя версия $v",
        "Sie haben die neueste Version $v", "Tienes la última versión $v", "Hai l'ultima versione $v", "Você tem a versão mais recente $v")
    fun downloadFailed(why: String) = tr("Download failed: $why", "Не вдалося завантажити: $why", "Не удалось загрузить: $why",
        "Download fehlgeschlagen: $why", "Error al descargar: $why", "Download non riuscito: $why", "Falha no download: $why")
    val fileCorrupted get() = tr("file is corrupted", "файл пошкоджений", "файл повреждён", "Datei ist beschädigt", "el archivo está dañado",
        "il file è danneggiato", "o arquivo está corrompido")
    val allowSource get() = tr(
        "Turn on “Allow from this source” and come back: the installation will start by itself",
        "Увімкніть «Дозволити з цього джерела» і поверніться: встановлення почнеться саме",
        "Включите «Разрешить установку из этого источника» и вернитесь: установка начнётся сама",
        "Aktivieren Sie „Dieser Quelle vertrauen“ und kehren Sie zurück: Die Installation startet von selbst",
        "Activa «Permitir de esta fuente» y vuelve: la instalación empezará sola",
        "Attiva «Consenti da questa fonte» e torna indietro: l'installazione partirà da sola",
        "Ative “Permitir desta fonte” e volte: a instalação começará sozinha",
    )

    /* ------------------------------------------------------------------ widget catalog */
    fun groupTitle(g: WidgetGroup) = when (g) {
        WidgetGroup.TIME -> tr("Time", "Час", "Время", "Zeit", "Hora", "Ora", "Hora")
        WidgetGroup.PC -> tr("Computer", "Компʼютер", "Компьютер", "Computer", "Ordenador", "Computer", "Computador")
        WidgetGroup.REMOTE -> tr("Remote", "Пульт", "Пульт", "Fernbedienung", "Mando", "Telecomando", "Controle")
        WidgetGroup.PHONE -> tr("Phone", "Телефон", "Телефон", "Telefon", "Teléfono", "Telefono", "Telefone")
    }

    fun widgetTitle(t: WidgetType): String = when (t) {
        WidgetType.CLOCK -> tr("Clock", "Годинник", "Часы", "Uhr", "Reloj", "Orologio", "Relógio")
        WidgetType.ANALOG -> tr("Analog clock", "Стрілковий годинник", "Стрелочные часы", "Analoguhr", "Reloj analógico", "Orologio analogico", "Relógio analógico")
        WidgetType.CALENDAR -> tr("Calendar", "Календар", "Календарь", "Kalender", "Calendario", "Calendario", "Calendário")
        WidgetType.STOPWATCH -> stopwatch
        WidgetType.TEMPS -> temperatures
        WidgetType.CPU -> "CPU"
        WidgetType.GPU -> "GPU"
        WidgetType.RAM -> "RAM"
        WidgetType.NET -> network
        WidgetType.CORES -> tr("CPU cores", "Ядра CPU", "Ядра CPU", "CPU-Kerne", "Núcleos de CPU", "Core CPU", "Núcleos da CPU")
        WidgetType.DISKS -> disks
        WidgetType.TOP -> topProcesses
        WidgetType.FANS -> fans
        WidgetType.PING -> tr("Ping", "Пінг", "Пинг", "Ping", "Ping", "Ping", "Ping")
        WidgetType.SYSTEM -> tr("System", "Система", "Система", "System", "Sistema", "Sistema", "Sistema")
        WidgetType.PC_BATTERY -> tr("Laptop battery", "Батарея ноутбука", "Батарея ноутбука", "Laptop-Akku", "Batería del portátil", "Batteria del portatile", "Bateria do notebook")
        WidgetType.APP -> tr("What's open", "Що відкрито", "Что открыто", "Was ist offen", "Qué está abierto", "Cosa è aperto", "O que está aberto")
        WidgetType.NOW_PLAYING -> nowPlaying
        WidgetType.VOLUME -> pcVolume
        WidgetType.PINS -> tr("Apps", "Програми", "Программы", "Apps", "Apps", "App", "Apps")
        WidgetType.TRACKPAD -> trackpad
        WidgetType.KEYBOARD -> keyboard
        WidgetType.HOTKEYS -> hotkeys
        WidgetType.MEDIA_KEYS -> tr("Media keys", "Медіакнопки", "Медиакнопки", "Medientasten", "Teclas multimedia", "Tasti multimediali", "Teclas de mídia")
        WidgetType.POWER -> power
        WidgetType.PHONE_BATTERY -> tr("Phone battery", "Батарея телефона", "Батарея телефона", "Telefon-Akku", "Batería del teléfono", "Batteria del telefono", "Bateria do telefone")
    }

    fun widgetHint(t: WidgetType): String = when (t) {
        WidgetType.CLOCK -> tr("Time, date, ping and connection to the PC", "Час, дата, пінг і зʼєднання з ПК", "Время, дата, пинг и соединение с ПК",
            "Uhrzeit, Datum, Ping und Verbindung zum PC", "Hora, fecha, ping y conexión con el PC", "Ora, data, ping e connessione al PC",
            "Hora, data, ping e conexão com o PC")
        WidgetType.ANALOG -> tr("A dial in the skin's style", "Циферблат у стилі скіна", "Циферблат в стиле скина", "Zifferblatt im Stil des Skins",
            "Una esfera al estilo del skin", "Un quadrante nello stile della skin", "Um mostrador no estilo da skin")
        WidgetType.CALENDAR -> tr("The month with today marked", "Місяць із сьогоднішнім днем", "Месяц с сегодняшним днём", "Der Monat mit dem heutigen Tag",
            "El mes con el día de hoy", "Il mese con il giorno di oggi", "O mês com o dia de hoje")
        WidgetType.STOPWATCH -> tr("Start, pause, reset", "Старт, пауза, скидання", "Старт, пауза, сброс", "Start, Pause, Zurücksetzen",
            "Iniciar, pausar, reiniciar", "Avvio, pausa, azzeramento", "Iniciar, pausar, zerar")
        WidgetType.TEMPS -> tr("CPU, GPU, hotspot, SSD, fan, disk", "CPU, GPU, hotspot, SSD, вентилятор, диск", "CPU, GPU, hotspot, SSD, вентилятор, диск",
            "CPU, GPU, Hotspot, SSD, Lüfter, Laufwerk", "CPU, GPU, hotspot, SSD, ventilador, disco", "CPU, GPU, hotspot, SSD, ventola, disco",
            "CPU, GPU, hotspot, SSD, ventoinha, disco")
        WidgetType.CPU -> tr("Load, clock, power", "Навантаження, частота, потужність", "Нагрузка, частота, мощность", "Auslastung, Takt, Leistung",
            "Carga, frecuencia, potencia", "Carico, frequenza, potenza", "Carga, frequência, potência")
        WidgetType.GPU -> tr("Load, VRAM, power", "Навантаження, VRAM, потужність", "Нагрузка, VRAM, мощность", "Auslastung, VRAM, Leistung",
            "Carga, VRAM, potencia", "Carico, VRAM, potenza", "Carga, VRAM, potência")
        WidgetType.RAM -> tr("Memory in use", "Зайнята памʼять", "Занятая память", "Belegter Speicher", "Memoria en uso", "Memoria in uso", "Memória em uso")
        WidgetType.NET -> tr("Download and upload speed", "Швидкість завантаження й віддачі", "Скорость загрузки и отдачи", "Download- und Upload-Geschwindigkeit",
            "Velocidad de descarga y subida", "Velocità di download e upload", "Velocidade de download e upload")
        WidgetType.CORES -> tr("Load and temperature of each core", "Навантаження й температура кожного ядра", "Нагрузка и температура каждого ядра",
            "Auslastung und Temperatur jedes Kerns", "Carga y temperatura de cada núcleo", "Carico e temperatura di ogni core",
            "Carga e temperatura de cada núcleo")
        WidgetType.DISKS -> tr("Volume usage, temperature and speed", "Заповненість томів, температура й швидкість", "Заполненность томов, температура и скорость",
            "Belegung der Volumes, Temperatur und Geschwindigkeit", "Uso de los volúmenes, temperatura y velocidad", "Occupazione dei volumi, temperatura e velocità",
            "Uso dos volumes, temperatura e velocidade")
        WidgetType.TOP -> tr("What is loading the PC right now", "Хто зараз навантажує ПК", "Кто сейчас нагружает ПК", "Was den PC gerade auslastet",
            "Qué está cargando el PC ahora", "Cosa sta caricando il PC adesso", "O que está pesando no PC agora")
        WidgetType.FANS -> tr("Speed of every fan", "Оберти кожного вентилятора", "Обороты каждого вентилятора", "Drehzahl jedes Lüfters",
            "Velocidad de cada ventilador", "Velocità di ogni ventola", "Rotação de cada ventoinha")
        WidgetType.PING -> tr("Latency, jitter and packet loss", "Затримка, джитер і втрати пакетів", "Задержка, джиттер и потери пакетов",
            "Latenz, Jitter und Paketverlust", "Latencia, jitter y pérdida de paquetes", "Latenza, jitter e perdita di pacchetti",
            "Latência, jitter e perda de pacotes")
        WidgetType.SYSTEM -> tr("PC name, Windows, uptime, processes", "Назва ПК, Windows, аптайм, процеси", "Имя ПК, Windows, аптайм, процессы",
            "PC-Name, Windows, Laufzeit, Prozesse", "Nombre del PC, Windows, tiempo activo, procesos", "Nome del PC, Windows, uptime, processi",
            "Nome do PC, Windows, tempo ligado, processos")
        WidgetType.PC_BATTERY -> tr("PC charge and power", "Заряд і живлення ПК", "Заряд и питание ПК", "Ladestand und Stromversorgung des PCs",
            "Carga y alimentación del PC", "Carica e alimentazione del PC", "Carga e energia do PC")
        WidgetType.APP -> tr("The app or game in the foreground", "Програма або гра на передньому плані", "Программа или игра на переднем плане",
            "Die App oder das Spiel im Vordergrund", "La app o el juego en primer plano", "L'app o il gioco in primo piano",
            "O app ou jogo em primeiro plano")
        WidgetType.NOW_PLAYING -> tr("Track, cover, ⏮ ⏯ ⏭", "Трек, обкладинка, ⏮ ⏯ ⏭", "Трек, обложка, ⏮ ⏯ ⏭", "Titel, Cover, ⏮ ⏯ ⏭",
            "Pista, portada, ⏮ ⏯ ⏭", "Brano, copertina, ⏮ ⏯ ⏭", "Faixa, capa, ⏮ ⏯ ⏭")
        WidgetType.VOLUME -> tr("Slider or knob, mute", "Повзунок або ручка, вимкнення звуку", "Ползунок или ручка, выключение звука",
            "Schieberegler oder Drehknopf, Stummschalten", "Deslizador o rueda, silenciar", "Cursore o manopola, muto", "Controle deslizante ou botão giratório, mudo")
        WidgetType.PINS -> tr("Launch apps from the PC taskbar", "Запуск програм з панелі задач ПК", "Запуск программ с панели задач ПК",
            "Apps aus der Taskleiste des PCs starten", "Abrir apps de la barra de tareas del PC", "Avvia app dalla barra delle applicazioni del PC",
            "Abrir apps da barra de tarefas do PC")
        WidgetType.TRACKPAD -> tr("PC mouse: tap, two fingers, drag", "Миша ПК: дотик, два пальці, перетягування", "Мышь ПК: касание, два пальца, перетаскивание",
            "PC-Maus: Tippen, zwei Finger, Ziehen", "Ratón del PC: toque, dos dedos, arrastrar", "Mouse del PC: tocco, due dita, trascinamento",
            "Mouse do PC: toque, dois dedos, arrastar")
        WidgetType.KEYBOARD -> tr("Type text on the PC", "Надрукувати текст на ПК", "Напечатать текст на ПК", "Text auf dem PC tippen",
            "Escribir texto en el PC", "Scrivi testo sul PC", "Digitar texto no PC")
        WidgetType.HOTKEYS -> tr("Desktop, Alt+Tab, screenshot…", "Робочий стіл, Alt+Tab, скріншот…", "Рабочий стол, Alt+Tab, скриншот…",
            "Desktop, Alt+Tab, Screenshot…", "Escritorio, Alt+Tab, captura…", "Desktop, Alt+Tab, screenshot…", "Área de trabalho, Alt+Tab, captura…")
        WidgetType.MEDIA_KEYS -> tr("Just ⏮ ⏯ ⏭ without a cover", "Лише ⏮ ⏯ ⏭ без обкладинки", "Только ⏮ ⏯ ⏭ без обложки", "Nur ⏮ ⏯ ⏭ ohne Cover",
            "Solo ⏮ ⏯ ⏭ sin portada", "Solo ⏮ ⏯ ⏭ senza copertina", "Só ⏮ ⏯ ⏭ sem capa")
        WidgetType.POWER -> tr("Lock, sleep, restart, shut down", "Блокування, сон, перезапуск, вимкнення", "Блокировка, сон, перезагрузка, выключение",
            "Sperren, Standby, Neustart, Herunterfahren", "Bloquear, suspender, reiniciar, apagar", "Blocca, sospendi, riavvia, spegni",
            "Bloquear, suspender, reiniciar, desligar")
        WidgetType.PHONE_BATTERY -> tr("Charge and temperature of this phone", "Заряд і температура цього телефона", "Заряд и температура этого телефона",
            "Ladestand und Temperatur dieses Telefons", "Carga y temperatura de este teléfono", "Carica e temperatura di questo telefono",
            "Carga e temperatura deste telefone")
    }
}
