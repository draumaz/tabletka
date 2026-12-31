package xyz.draumaz.tabletka.domain

enum class RouteOfAdministration(
    val wireValue: String,
    val displayName: String,
    val shortName: String,
    val defaultUnit: String = "mg",
    val isLocalOnly: Boolean = false,
) {
    ORAL("oral", "Oral", "Oral", "mg"),
    SUBLINGUAL("sublingual", "Sublingual", "SL", "mg"),
    BUCCAL("buccal", "Buccal", "Buccal", "mg"),
    INSUFFLATION("insufflation", "Insufflation", "IN", "mg"),
    INHALATION("inhalation", "Inhalation", "Inh", "mg"),
    INTRAVENOUS("intravenous", "Intravenous", "IV", "mg"),
    INTRAMUSCULAR("intramuscular", "Intramuscular", "IM", "mg"),
    SUBCUTANEOUS("subcutaneous", "Subcutaneous", "SC", "mg"),
    TRANSDERMAL("transdermal", "Transdermal", "TD", "mg"),
    TOPICAL("topical", "Topical", "Top", "mg", isLocalOnly = true),
    RECTAL("rectal", "Rectal", "Rect", "mg"),
    OTHER("other", "Other", "Other", "mg");

    val isInjectable: Boolean get() = this == INTRAMUSCULAR || this == SUBCUTANEOUS || this == INTRAVENOUS

    companion object {
        fun parse(raw: String?): RouteOfAdministration {
            val k = raw?.trim()?.lowercase().orEmpty()
            return when (k) {
                "oral", "po", "ingested", "swallowed", "drink" -> ORAL
                "sublingual", "sl", "dissolved" -> SUBLINGUAL
                "buccal", "cheek" -> BUCCAL
                "insufflation", "insufflated", "intranasal", "snorted", "in", "nasal" -> INSUFFLATION
                "inhalation", "inhaled", "smoked", "vaporized", "vaped", "inh" -> INHALATION
                "intravenous", "iv" -> INTRAVENOUS
                "intramuscular", "im" -> INTRAMUSCULAR
                "subcutaneous", "sc", "subq", "sq" -> SUBCUTANEOUS
                "transdermal", "patch", "td" -> TRANSDERMAL
                "topical", "cream", "gel" -> TOPICAL
                "rectal", "intrarectal", "plugged", "boofed" -> RECTAL
                else -> entries.firstOrNull { it.wireValue == k } ?: OTHER
            }
        }
    }
}

enum class MealState(val wireValue: String, val displayName: String, val fedFraction: Double) {
    EMPTY("empty", "Empty stomach", 0.0),
    LIGHT("light", "Light meal", 0.5),
    FULL("full", "Full meal", 1.0);

    companion object {
        fun parse(raw: String?): MealState? =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class RelativeAmount(val code: Int, val label: String) {
    MUCH_LESS(1, "Much less than usual"),
    LESS(2, "Less than usual"),
    USUAL(3, "Usual amount"),
    MORE(4, "More than usual"),
    MUCH_MORE(5, "Much more than usual");

    companion object {
        fun fromCode(code: Int?): RelativeAmount? = entries.firstOrNull { it.code == code }
    }
}
