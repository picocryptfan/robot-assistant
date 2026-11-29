// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.BrainError
import app.heyrobot.core.BrainMsg
import app.heyrobot.core.DoneReason
import app.heyrobot.core.OneShotBudget
import app.heyrobot.core.OneShotResult
import app.heyrobot.core.OneShotTransport
import app.heyrobot.core.ReplyVoice
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ShotStrings
import app.heyrobot.core.shots.ShotEntry
import app.heyrobot.core.shots.ShotStore
import app.heyrobot.lock.clearLocks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// m02u-1 (fix-cr-14-g, code-review-14b): a screenshot question whose answer fails, times out empty or is cancelled said
// "I didn't find that in the screenshots I've read." (PanelShots.kt:62-66: every outcome but Done and TimedOut is "").
// Asked for real through PanelShots, with one indexed screenshot that MediaStore still lists and the model replaced by
// [Model]. On the base none of this compiles: PanelShots takes no OneShotTransport (it calls BrainOneShots itself).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelShotsOutcomeTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    /** The one VoiceHub reads from: it keeps the first test's for the whole run (PanelShotsLockTest). */
    private val ctx: Context by lazy { VoiceHub.init(ApplicationProvider.getApplicationContext()); VoiceHub.app }
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val askEn = "What's the booking number in my screenshot of the hotel page?"
    private val askFr = "C'est quoi le numéro de réservation dans ma capture d'écran de l'hôtel ?"

    @Before fun open() {
        val kg = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
        kg.setIsDeviceLocked(false)
        kg.setKeyguardLocked(false)
        Robolectric.buildContentProvider(Shots::class.java).create(ProviderInfo().apply { authority = MediaStore.AUTHORITY })
    }

    @After fun lockOff() = ctx.clearLocks()

    /** MediaStore listing the one screenshot, so the index's hit is still there to answer from. */
    class Shots : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
            MatrixCursor(arrayOf(MediaStore.Images.Media._ID, MediaStore.MediaColumns.GENERATION_ADDED, MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DATE_ADDED)).apply { addRow(arrayOf<Any>(ID, 1L, "Pictures/Screenshots/", 1_763_700_000L)) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    /** The model: streams [streams] (when given), then ends with [result]. */
    private class Model(private val streams: String?, private val result: OneShotResult) : OneShotTransport {
        var asked = 0
        override suspend fun run(req: BrainMsg.OneShot, budget: OneShotBudget, onText: (String) -> Unit): OneShotResult {
            asked++
            streams?.let(onText)
            return result
        }
    }

    private class Asked(val text: String, val said: String, val done: DoneReason?)

    private fun ask(model: Model, question: String = askEn): Asked {
        val langs = if (question == askFr) fr else en
        val replies = PanelReplies(MutableStateFlow(PanelState(convId = "c", turns = listOf(UiTurn("r", TurnRole.ASSISTANT, "")))))
        val voice = ReplyVoice().also { it.start("r") }
        val said = ArrayList<String>()
        var done: DoneReason? = null
        val shots = PanelShots(replies, voice, speak = { true }, say = { said += it }, finish = { _, d -> done = d },
            load = { ShotStore.Load.Ready(mapOf(ID to HOTEL)) }, oneShots = model)
        assertTrue(runBlocking { shots.run("r", question, langs, attached = false, helperMode = false, untrusted = false) })
        voice.feed("r", " ", true).forEach { said += it }
        assertEquals("the question never reached the model", 1, model.asked)
        return Asked(replies.text("r").orEmpty(), said.joinToString(" "), done)
    }

    private fun claimsNothing(a: Asked, l: Langs) {
        val nothing = ShotStrings.nothing().render(l)
        assertTrue(a.text.isNotBlank())
        assertNotEquals(nothing, a.text)
        assertFalse(a.said, a.said.contains(nothing.substringBefore(" dans").substringBefore(" in the")))
    }

    // m02u-1: no model ready (Failed NOT_LOADED): the base says the screenshots hold nothing; it must say the model isn't ready.
    @Test fun noModelReadyDoesntSayTheScreenshotsHoldNothing() =
        claimsNothing(ask(Model(null, OneShotResult.Failed(BrainError.NOT_LOADED, unavailable = true))), en)

    // m02u-1, in French: « Je n'ai pas trouvé ça… » on the base.
    @Test fun noModelReadyDoesntSayTheScreenshotsHoldNothingInFrench() =
        claimsNothing(ask(Model(null, OneShotResult.Failed(BrainError.NOT_LOADED, unavailable = true)), askFr), fr)

    // m02u-1: the model failed mid-answer (ENGINE), with nothing streamed: the base says nothing was found.
    @Test fun aModelFailureDoesntSayTheScreenshotsHoldNothing() =
        claimsNothing(ask(Model(null, OneShotResult.Failed(BrainError.ENGINE))), en)

    // m02u-1: two minutes and no word yet (TimedOut ""): a took-too-long line, not the failure's, in both languages.
    @Test fun aTimeOutWithNothingYetSaysItTookTooLong() {
        val slow = ask(Model(null, OneShotResult.TimedOut("")))
        claimsNothing(slow, en)
        assertNotEquals(ask(Model(null, OneShotResult.Failed(BrainError.ENGINE))).text, slow.text)
        claimsNothing(ask(Model(null, OneShotResult.TimedOut("")), askFr), fr)
    }

    // m02u-1: a cancelled answer keeps what streamed and ends CANCELLED; the base swaps it for "I didn't find that…", END.
    @Test fun aCancelledAnswerKeepsWhatStreamed() {
        val a = ask(Model("Your booking number is HX4", OneShotResult.Cancelled))
        assertEquals("Your booking number is HX4", a.text.trim())
        assertEquals(DoneReason.CANCELLED, a.done)
    }

    // m02u-1, guards (pass on the base once it compiles): a partial answer at the time-out is kept; a full answer is
    // shown and ends END; a Done with no text is the one model outcome that still says nothing was found.
    @Test fun answersAndATimedOutPartialStand() {
        assertEquals("Booking number HX48", ask(Model("Booking number HX48", OneShotResult.TimedOut("Booking number HX48"))).text.trim())
        val done = ask(Model("The booking number is HX48213.", OneShotResult.Done("The booking number is HX48213.", DoneReason.END)))
        assertEquals("The booking number is HX48213.", done.text.trim())
        assertEquals(DoneReason.END, done.done)
        assertEquals(ShotStrings.nothing().render(en), ask(Model(null, OneShotResult.Done("", DoneReason.END))).text)
        assertEquals(ShotStrings.nothing().render(fr), ask(Model(null, OneShotResult.Done("  ", DoneReason.END)), askFr).text)
    }

    private companion object {
        const val ID = 4207L
        val HOTEL = ShotEntry(ID, 1_763_700_000_000L, "Harbour Hotel booking confirmed. Booking number HX48213. Hôtel du Port : réservation confirmée, numéro de réservation HX48213. Check-in 28 Nov.")
    }
}
