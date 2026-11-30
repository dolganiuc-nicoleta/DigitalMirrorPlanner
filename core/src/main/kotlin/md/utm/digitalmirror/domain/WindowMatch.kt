package md.utm.digitalmirror.domain

/**
 * Măsurarea automată pe calculator: ce program e activ și la ce activitate lucrezi în el.
 *  - numele prietenos al programului („devenv” → „Visual Studio”);
 *  - titlul curățat („Moodle – Google Chrome” → „Moodle”);
 *  - distragerile (YouTube, Instagram…) după titlul ferestrei;
 *  - activitatea de azi care se potrivește cu titlul („Laborator PAD - Word” → „Laborator PAD”).
 * Nu depinde de sistemul de operare, deci se poate testa simplu.
 */
object WindowMatch {

    enum class Kind { WORK, DISTRACTION, IDLE }

    private val APP_NAMES = mapOf(
        "devenv" to "Visual Studio", "code" to "VS Code", "idea64" to "IntelliJ IDEA", "studio64" to "Android Studio",
        "rider64" to "Rider", "pycharm64" to "PyCharm", "winword" to "Word", "excel" to "Excel", "powerpnt" to "PowerPoint",
        "onenote" to "OneNote", "acrord32" to "Acrobat", "chrome" to "Chrome", "msedge" to "Edge", "firefox" to "Firefox",
        "opera" to "Opera", "brave" to "Brave", "teams" to "Teams", "ms-teams" to "Teams", "zoom" to "Zoom",
        "discord" to "Discord", "telegram" to "Telegram", "spotify" to "Spotify", "explorer" to "Explorer",
        "notepad" to "Notepad", "windowsterminal" to "Terminal", "obsidian" to "Obsidian", "notion" to "Notion",
        "steam" to "Steam"
    )

    private val BROWSERS = setOf("chrome", "msedge", "firefox", "opera", "brave")

    // ce se taie de la sfârșitul titlurilor („… - Google Chrome”, „… — Mozilla Firefox”)
    private val SUFFIX = Regex("""\s+[-–—|]\s+(Google Chrome|Microsoft Edge|Mozilla Firefox|Opera|Brave|Word|Excel|PowerPoint|Visual Studio.*|Microsoft Visual Studio.*)$""")

    /** Distragerile obișnuite; titlul ferestrei (al tabului din browser) le conține. */
    private val DISTRACTIONS = listOf(
        "youtube", "instagram", "facebook", "tiktok", "netflix", "twitter", "reddit", "9gag", "twitch", "pinterest", " x.com", "/ x"
    )
    private val DISTRACTION_APPS = setOf("steam", "spotify")

    fun appName(exe: String): String = APP_NAMES[exe.lowercase()] ?: exe.replaceFirstChar { it.uppercase() }

    /** Numele de afișat: aplicația noastră rulează în Java, dar titlul ferestrei o arată („DigitalMirror”). */
    fun displayName(exe: String, title: String): String =
        if (exe.lowercase() in setOf("java", "javaw") && title.startsWith("DigitalMirror")) "DigitalMirror" else appName(exe)

    fun cleanTitle(title: String): String = title.replace(SUFFIX, "").trim()

    fun kind(exe: String, title: String): Kind {
        val t = " " + PlanParser.fold(title)
        val e = exe.lowercase()
        return if (e in DISTRACTION_APPS || DISTRACTIONS.any { t.contains(it) }) Kind.DISTRACTION else Kind.WORK
    }

    fun isBrowser(exe: String) = exe.lowercase() in BROWSERS

    // cuvintele care nu spun nimic despre activitate
    private val STOP = setOf(
        "si", "de", "la", "cu", "pe", "in", "din", "pentru", "the", "and", "new", "tab", "document", "untitled", "fara", "titlu",
        "google", "chrome", "microsoft", "edge", "word", "excel", "visual", "studio", "mozilla", "firefox"
    )

    private fun words(text: String): Set<String> =
        PlanParser.fold(text).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length >= 3 && it !in STOP }.toSet()

    /**
     * Activitatea care se potrivește cel mai bine cu fereastra: cele mai multe cuvinte comune între titlul ei
     * și titlul ferestrei (sau numele programului, pentru „Visual Studio” → „Lucru în Visual Studio”).
     * Trebuie să se potrivească cel puțin jumătate din cuvintele activității, ca „Proiect” să nu prindă orice.
     * @param activities titlurile activităților de azi, după id
     * @return id-ul activității, sau null
     */
    fun <K> bestActivity(exe: String, title: String, activities: Map<K, String>): K? {
        val window = words(title) + words(appName(exe))
        if (window.isEmpty()) return null
        return activities.mapNotNull { (id, name) ->
            val wanted = words(name)
            if (wanted.isEmpty()) return@mapNotNull null
            val common = wanted.count { w -> window.any { it == w || (w.length >= 5 && it.startsWith(w.take(5))) } }
            if (common * 2 >= wanted.size && common > 0) Triple(id, common, wanted.size) else null
        }.maxWithOrNull(compareBy({ it.second }, { -it.third }))?.first
    }
}
