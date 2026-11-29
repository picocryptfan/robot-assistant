// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

// Pure. Car mode's Directions slot (docs/plans/car-directions-plan.md, N1): which notification is your maps app's next
// turn, and what of it the car screen may show. The app reads a notification's fields only after [NextTurns.ours]
// said yes, and keeps only what [NextTurns.take] gives: the distance and the street, in RAM. The arrow (a bitmap)
// stays in the app.

/** The next turn as your maps app wrote it: [distance] never converted ("190 m", "1,2 km"), [street] possibly empty. */
data class NextTurn(val distance: String, val street: String) {
    override fun toString(): String = "NextTurn(…)" // l10n: not text (toString, for the logs: never what the turn says)
}

object NextTurns {
    /** The street is shorter than this, or the notification isn't a turn. */
    const val MAX_TEXT = 120
    private const val NAVIGATION = "navigation" // Notification.CATEGORY_NAVIGATION; l10n: not text
    private val HIDDEN = Regex("[\\p{Cc}\\p{Cf}]")
    private val SPACES = Regex("\\s+")
    /** A number (dot or comma) and a unit, in English and French alike: "190 m", "1,2 km", "0.3 mi", "500 ft", "80 yd". */
    private val DISTANCE = Regex("\\d{1,5}(?:[.,]\\d{1,2})?[ \\u00A0\\u202F]?(?:m|km|ft|yd|mi)") // l10n: not text

    /**
     * Whether a notification may be read at all: your maps app's own ([mapsPkg], its signer as pinned, [pinOk]), ongoing,
     * in the navigation category. Every other notification is dropped on these alone, before a field of it is read.
     */
    fun ours(pkg: String?, mapsPkg: String?, pinOk: Boolean, ongoing: Boolean, category: String?): Boolean =
        pkg != null && pkg == mapsPkg && pinOk && ongoing && category == NAVIGATION

    /** N1: the turn, or null when the notification isn't your maps app's navigation notification in the shape Robot reads. */
    fun take(pkg: String?, mapsPkg: String?, pinOk: Boolean, ongoing: Boolean, category: String?, title: String?, text: String?): NextTurn? {
        if (!ours(pkg, mapsPkg, pinOk, ongoing, category)) return null
        val distance = clean(title)
        if (!DISTANCE.matches(distance)) return null
        val street = clean(text)
        if (street.length >= MAX_TEXT) return null
        return NextTurn(distance, street)
    }

    private fun clean(s: String?): String = s.orEmpty().replace(HIDDEN, " ").replace(SPACES, " ").trim()
}
