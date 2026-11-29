// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** [PairWalkCases] in English, on a tall phone so each step's lines are all on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xhdpi")
class PairWalkTest : PairWalkCases() {
    override val w = PairWords(
        s7 = listOf("Waiting for ", "Sam", " to compare"),
        s8 = listOf("Sam", " compared: they match on their phone."),
        s9 = "You checked: they match. Verified on this phone.",
        s10 = "Not verified yet: compare, then tap They match.",
        s11 = "They don't match",
        s12 = "Robot ended this pairing: someone may be in between. Pair again in person.",
        s13 = listOf("The numbers didn't match on ", "Sam", "'s phone, so Robot ended this pairing. Pair again in person."),
        s14 = listOf("Waiting for ", "Sam", " to finish"),
        s16 = listOf("Paired with ", "Sam", ", not verified yet."),
        s17 = listOf("Sam", "'s phone hasn't answered yet. It will when Robot is open there."),
        s18 = "Finish pairing",
        s19 = "Your code expired before anyone used it.",
        s20 = "Make a new code",
        s21 = listOf("Sam", "'s Robot switched you both to Anonymous"),
    )
}
