package app.nexusvpn.core.config

/** Guesses the country a server is named after, from a flag emoji, a country name or an upper-case code. */
object CountryGuess {
    private val names = listOf(
        "IR" to listOf("iran", "tehran", "ایران", "تهران"),
        "DE" to listOf("germany", "deutschland", "frankfurt", "آلمان", "المان"),
        "TR" to listOf("turkey", "türkiye", "turkiye", "istanbul", "ترکیه"),
        "GB" to listOf("united kingdom", "england", "britain", "london", "انگلیس", "انگلستان"),
        "NL" to listOf("netherlands", "holland", "amsterdam", "هلند"),
        "US" to listOf("united states", "america", "آمریکا", "امریکا"),
        "FR" to listOf("france", "paris", "فرانسه"),
        "FI" to listOf("finland", "helsinki", "فنلاند"),
        "SE" to listOf("sweden", "stockholm", "سوئد"),
        "NO" to listOf("norway", "نروژ"),
        "DK" to listOf("denmark", "دانمارک"),
        "CH" to listOf("switzerland", "zurich", "سوئیس"),
        "AT" to listOf("austria", "vienna", "اتریش"),
        "PL" to listOf("poland", "warsaw", "لهستان"),
        "RU" to listOf("russia", "moscow", "روسیه"),
        "AE" to listOf("emirates", "dubai", "امارات", "دبی"),
        "JP" to listOf("japan", "tokyo", "ژاپن"),
        "SG" to listOf("singapore", "سنگاپور"),
        "CA" to listOf("canada", "toronto", "کانادا"),
        "IT" to listOf("italy", "milan", "ایتالیا"),
        "ES" to listOf("spain", "madrid", "اسپانیا"),
        "BE" to listOf("belgium", "بلژیک"),
        "IE" to listOf("ireland", "ایرلند"),
        "UA" to listOf("ukraine", "اوکراین"),
    )

    // Only as separate upper-case words, so ordinary words such as "it" or "no" never match.
    private val codes = (names.map { it.first } + "UK" + "USA").toSet() - "NO" - "IT" - "BE"

    fun of(name: String): String? {
        flagEmoji(name)?.let { return it }
        val lower = name.lowercase()
        names.firstOrNull { (_, words) -> words.any { it in lower } }?.let { return it.first }
        val code = name.split(Regex("[^A-Za-z]+")).firstOrNull { it in codes } ?: return null
        return when (code) {
            "UK" -> "GB"
            "USA" -> "US"
            else -> code
        }
    }

    private fun flagEmoji(name: String): String? {
        var i = 0
        var first: Char? = null
        while (i < name.length) {
            val cp = name.codePointAt(i)
            if (cp in 0x1F1E6..0x1F1FF) {
                val letter = 'A' + (cp - 0x1F1E6)
                val a = first
                if (a != null) return "$a$letter"
                first = letter
            } else {
                first = null
            }
            i += Character.charCount(cp)
        }
        return null
    }
}
