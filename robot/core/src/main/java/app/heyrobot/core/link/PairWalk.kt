// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

/**
 * r2r-pair-walkthrough F4 (docs/plans/r2r-pair-walkthrough.md, States): one pairing's walkthrough on this phone, as :link
 * keeps it, so a restart, a recreated Pair page or a notice resumes at the stored step. [role]: this phone showed the code
 * ([C]) or used it ([U]). [mine] and [theirAnswer]: a compare answer ([MATCH], [LATER], [NO_MATCH]) or null. [theirStep]:
 * the other phone's last step as its pair.step said. [started]: epoch seconds. Pure.
 */
class PairWalk(
    val role: String,
    val step: String,
    val mine: String? = null,
    val theirStep: String? = null,
    val theirAnswer: String? = null,
    val started: Long = 0,
) {
    /** Not done and not ended: People and the person page offer Finish pairing. */
    val open: Boolean get() = step != DONE && step != ENDED

    companion object {
        const val C = "C" // l10n: not text (a role)
        const val U = "U" // l10n: not text (a role)
        const val CODE = "CODE" // l10n: not text (a step)
        const val HELLO = "HELLO" // l10n: not text (a step)
        const val WHO = "WHO" // l10n: not text (a step)
        const val COMPARE = "COMPARE" // l10n: not text (a step)
        const val PERMS = "PERMS" // l10n: not text (a step)
        const val DONE = "DONE" // l10n: not text (a step)
        const val ENDED = "ENDED" // l10n: not text (a step)
        const val MATCH = "match" // l10n: not text (an answer)
        const val LATER = "later" // l10n: not text (an answer)
        const val NO_MATCH = "no match" // l10n: not text (an answer)
        /** A code's end, as codeEnd says it ([LinkIpcProtocol.CODE_END]). */
        const val EXPIRED = "expired" // l10n: not text (a code's end)
        const val CANCELLED = "cancelled" // l10n: not text (a code's end)

        val ROLES = listOf(C, U)
        val STEPS = listOf(CODE, HELLO, WHO, COMPARE, PERMS, DONE, ENDED)
        val ANSWERS = listOf(MATCH, LATER, NO_MATCH)
        val ENDS = listOf(EXPIRED, CANCELLED)

        /** A walk is told and kept 7 days at most (F5). */
        const val KEEP_S = 7L * 24 * 3600

        /** A step's index in [STEPS], or -1: what a frame carries. */
        fun stepCode(s: String?): Int = if (s == null) -1 else STEPS.indexOf(s)
        fun answerCode(a: String?): Int = if (a == null) -1 else ANSWERS.indexOf(a)
        fun step(code: Int): String? = STEPS.getOrNull(code)
        fun answer(code: Int): String? = ANSWERS.getOrNull(code)
    }
}
