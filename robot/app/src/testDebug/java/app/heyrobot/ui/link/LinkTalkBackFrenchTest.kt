package app.heyrobot.ui.link

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TB-2 in French (Robot's French says tu): LinkTalkBackRows on the fr-rCA strings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
class LinkTalkBackFrenchTest : LinkTalkBackRows() {
    // « Refuser la demande de Sam », « Débloquer Sam »: the builder's words may differ; each names its person.
    override val decline = "Refuser"
    override val unblock = "Débloquer"
    override val lang = "fr"
    override val samWords = "les photos du chalet"
    override val alexWords = "la carte du lac"
}
