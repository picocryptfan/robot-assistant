// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** [PairWalkCases] in Québec French ("tu"; U+00A0 before a colon), on a tall phone so each step's lines are all on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "fr-rCA-w411dp-h1600dp-xhdpi")
class PairWalkFrenchTest : PairWalkCases() {
    override val w = PairWords(
        s7 = listOf("En attente que ", "Sam", " compare"),
        s8 = listOf("Sam", " a comparé : ils correspondent sur son téléphone."),
        s9 = "Tu as vérifié : ils correspondent. Vérifié sur ce téléphone.",
        s10 = "Pas encore vérifié : compare, puis touche Ils correspondent.",
        s11 = "Ils ne correspondent pas",
        s12 = "Robot a mis fin à ce jumelage : quelqu’un est peut-être entre les deux. Refais-le en personne.",
        s13 = listOf("Les chiffres ne correspondaient pas sur le téléphone de ", "Sam", ", alors Robot a mis fin à ce jumelage. Refais-le en personne."),
        s14 = listOf("En attente que ", "Sam", " termine"),
        s16 = listOf("Jumelage avec ", "Sam", " terminé, pas encore vérifié."),
        s17 = listOf("Le téléphone de ", "Sam", " n’a pas encore répondu. Il le fera quand Robot y sera ouvert."),
        s18 = "Terminer le jumelage",
        s19 = "Ton code a expiré avant que quelqu’un l’utilise.",
        s20 = "Créer un nouveau code",
        s21 = listOf("Le Robot de ", "Sam", " a mis ton téléphone et le sien en mode anonyme"),
    )
}
