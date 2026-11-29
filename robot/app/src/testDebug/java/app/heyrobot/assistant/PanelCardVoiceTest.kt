// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.os.Handler
import android.os.Looper
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Action
import app.heyrobot.core.AskWhy
import app.heyrobot.core.CardAnswer
import app.heyrobot.core.Cue
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.ShowSource
import app.heyrobot.core.TextTarget
import app.heyrobot.core.TextVia
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.PanelStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.TurnStrings
import app.heyrobot.voice.SpeechToText
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Answering a card by voice (PanelCardVoice, from PanelController in 1.1): a spoken yes answers the newest waiting card
 * and no other, a no or "cancel" declines it, anything else gets one more listen and then only a chime; a stopped
 * listening's late words answer nothing; Robot listens only while the panel is open, a card waits and you are talking to
 * it (spoken replies, a spoken question or a wake-word panel), and with spoken replies only 350 ms after its voice has
 * stopped; a routine card that only a tap answers takes no spoken yes, and a card that needs a tap says why. What counts
 * as yes or no is core CardAnswer's (CardAnswerTest); here, what the panel does with it. The speech callbacks are posted
 * to the main looper, so the looper drives them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelCardVoiceTest {
    private val scope = MainScope()
    private val looper = shadowOf(Looper.getMainLooper())
    private val state = MutableStateFlow(PanelState("c"))
    private val replies = PanelReplies(state)
    private var shown = true
    private val screen = PanelScreenShare(scope, state, { shown }, { 0L }, { Langs.EN }) { true to true }
    private val stt = FakeStt()
    private var settings = RobotSettings()
    private var speaking = false
    private var spokenTurn = true
    private var tapOnly: Pair<String, String>? = null
    private var wakePaused: Boolean? = null
    private var carQuiet = false
    private var carTrusted = true
    private var sayIn = Langs.EN
    /** What the card buttons were given, as "confirm <id> <yes>" or "choose <id> <index>". */
    private val answers = mutableListOf<String>()
    private val notices = mutableListOf<String>()
    private val said = mutableListOf<String>()
    private val plain = mutableListOf<String>()
    private val cues = mutableListOf<Cue>()

    private val voice = PanelCardVoice(state, replies, screen, object : PanelCardVoice.Port {
        override val main = Handler(Looper.getMainLooper())
        override val stt: SpeechToText get() = this@PanelCardVoiceTest.stt
        override val settings get() = this@PanelCardVoiceTest.settings
        override val speaking get() = this@PanelCardVoiceTest.speaking
        override val shown get() = this@PanelCardVoiceTest.shown
        override val spokenTurn get() = this@PanelCardVoiceTest.spokenTurn
        override val turnLangs = Langs.EN
        override fun screenLangs() = Langs.EN
        override val routineTapOnly get() = tapOnly
        override fun wakePaused(paused: Boolean) { wakePaused = paused }
        override fun notify(text: String) {
            notices += text
            state.update { it.copy(notice = Notice(text)) }
        }
        override fun speakRobot(text: String) { said += text }
        override fun said(p: Phrase) = p.render(sayIn)
        override fun speak(text: String) { plain += text }
        override fun cue(c: Cue) { cues += c }
        override fun confirm(actionId: String, yes: Boolean) { answers += "confirm $actionId $yes" }
        override fun choose(actionId: String, index: Int) { answers += "choose $actionId $index" }
        override val carQuiet get() = this@PanelCardVoiceTest.carQuiet
        override val carTrusted get() = this@PanelCardVoiceTest.carTrusted
    })

    @After fun end() = scope.cancel()

    private fun card(id: String, status: ActionStatus = ActionStatus.PENDING, choices: List<String> = emptyList(), tapFor: AskWhy? = null,
        personal: Boolean = false) = UiAction(id, null, "Text Mom", status, null, choices = choices, tapFor = tapFor, personal = personal)

    /** Replies holding [cards] (one reply per list), the turn waiting on a card, replies [speak]ing or not. */
    private fun wait(vararg cards: List<UiAction>, speak: Boolean = false) = state.update { st ->
        st.copy(phase = Phase.CONFIRMING, speak = speak, turns = cards.mapIndexed { i, a -> UiTurn("r$i", TurnRole.ASSISTANT, "", actions = a) })
    }

    private fun idle() = looper.idleFor(Duration.ZERO)

    private val hint = PanelStrings.cardHint().render(Langs.EN)

    private val names = app.heyrobot.core.HelperName.all(RobotSettings(helpers = listOf(app.heyrobot.core.helpers.HelperConfig.claude())))
    private var silent = 0

    @Test fun theChoiceCard_oneWordAnswersIt_aYesDoesnt() {
        wait(listOf(card("c")))
        voice.choiceWaits("c", names, "claude") { silent++ }
        assertFalse(voice.answer("yes", spoken = true))
        assertFalse(voice.answer("what's the weather", spoken = true))
        assertTrue(voice.answer("the helper", spoken = true))
        assertTrue(voice.answer("ask Claude", spoken = true))
        assertTrue(voice.answer("here", spoken = true))
        assertTrue(voice.answer("Robot", spoken = true))
        assertEquals(listOf("confirm c true", "confirm c true", "confirm c false", "confirm c false"), answers)
        voice.choiceDone()
        assertTrue("only that card", voice.answer("yes", spoken = true))
    }

    @Test fun theChoiceCard_silenceOrWordsItCantUse_RobotTries() {
        wait(listOf(card("c")))
        voice.choiceWaits("c", names, "claude") { silent++ }
        voice.waiting()
        stt.last.onError(SpeechToText.Reason.NO_SPEECH, "nothing heard")
        idle()
        // Silence isn't an answer: the card keeps its whole wait, as for a typed question (PanelHelperTurn.askChoice's timer ends it).
        assertEquals(0, silent)
        assertEquals("listens once more", Phase.LISTENING, state.value.cardHearing)
        stt.last.onError(SpeechToText.Reason.NO_SPEECH, "nothing heard")
        idle()
        assertEquals(0, silent)
        assertNull("then it waits for a tap", state.value.cardHearing)
        assertEquals(emptyList<String>(), notices)
        voice.micPressed()
        stt.last.onFinal("hmm")
        idle()
        assertEquals("heard once more", 0, silent)
        stt.last.onFinal("hmm again")
        idle()
        assertEquals(1, silent)
    }

    @Test fun theChoiceCard_spokenAnswersFollowAnswerCardsByVoice() {
        settings = RobotSettings(voiceCards = false)
        wait(listOf(card("c")))
        voice.choiceWaits("c", names, "claude") { silent++ }
        assertFalse(voice.answer("the helper", spoken = true))
        assertTrue("typed still works", voice.answer("the helper", spoken = false))
    }

    @Test fun aSpokenYesConfirmsTheNewestWaitingCardAndOnlyIt() {
        wait(listOf(card("old")), listOf(card("new"), card("done", ActionStatus.DONE)))
        voice.waiting()
        assertEquals(1, stt.starts.size)
        assertTrue("a card's answer is a short one", stt.starts.single().second)
        assertEquals(Phase.LISTENING, state.value.cardHearing)
        assertEquals(true, wakePaused)
        stt.last.onPartial("ye")
        idle()
        assertEquals("ye", state.value.partial)
        stt.last.onEndOfSpeech()
        idle()
        assertEquals(Phase.TRANSCRIBING, state.value.cardHearing)
        assertEquals(false, wakePaused)
        stt.last.onFinal("yes")
        assertEquals("nothing happens before the main thread takes it", emptyList<String>(), answers)
        idle()
        assertEquals(listOf("confirm new true"), answers)
        assertNull(state.value.cardHearing)
        assertEquals("", state.value.partial)
        assertEquals("the phase stays the turn's", Phase.CONFIRMING, state.value.phase)
    }

    @Test fun noAndCancelDeclineAndATypedYesStillWorksWithVoiceAnswersOff() {
        wait(listOf(card("a")))
        assertTrue(voice.answer("no", spoken = true))
        assertTrue(voice.answer("cancel", spoken = true))
        assertEquals(listOf("confirm a false", "confirm a false"), answers)
        answers.clear()
        settings = settings.copy(voiceCards = false)
        assertFalse(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertTrue(voice.answer("yes", spoken = false))
        assertEquals(listOf("confirm a true"), answers)
        // Off: a waiting card doesn't open the microphone either.
        voice.waiting()
        assertEquals(0, stt.starts.size)
    }

    @Test fun anUnrelatedPhraseAnswersNothingAndGetsOneMoreListenThenOnlyAChime() {
        wait(listOf(card("a")))
        assertFalse(voice.answer("what's the weather tomorrow", spoken = true))
        assertFalse(voice.answer("yes and text dad too", spoken = true))
        voice.waiting()
        stt.last.onFinal("what's the weather tomorrow")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(listOf(hint), notices)
        assertEquals("one more listen", 2, stt.starts.size)
        stt.last.onFinal("hmm, maybe")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(listOf(Cue.CHIME), cues)
        assertEquals("no third listen", 2, stt.starts.size)
        assertNull(state.value.cardHearing)
        // A new card starts the count over.
        voice.waiting()
        stt.last.onFinal("")
        idle()
        assertEquals(4, stt.starts.size)
    }

    @Test fun withSpokenRepliesTheRetrySaysHowToAnswerAndListensOnlyOnceRobotHasStopped() {
        wait(listOf(card("a")), speak = true)
        voice.waiting()
        assertEquals(listOf(TurnStrings.sayYesOrNo().render(Langs.EN)), said)
        assertEquals("not while Robot talks", 0, stt.starts.size)
        // A sentence ends between two: the voice is still talking 350 ms later, so nothing listens.
        speaking = true
        voice.speakingStopped()
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(0, stt.starts.size)
        speaking = false
        voice.speakingStopped()
        looper.idleFor(Duration.ofMillis(349))
        assertEquals(0, stt.starts.size)
        looper.idleFor(Duration.ofMillis(1))
        assertEquals(1, stt.starts.size)
        // Once it listened, the voice stopping again opens nothing more.
        voice.speakingStopped()
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(1, stt.starts.size)
        // A miss: the hint, the prompt again, and another listen after the voice.
        stt.last.onFinal("pizza")
        idle()
        assertEquals(listOf(hint), notices)
        assertEquals(2, said.size)
        assertEquals(1, stt.starts.size)
        voice.speakingStopped()
        looper.idleFor(Duration.ofMillis(350))
        assertEquals(2, stt.starts.size)
    }

    @Test fun aPromptAlreadySaidIsNotSaidAgainButStillListens() {
        wait(listOf(card("a")), speak = true)
        voice.saidPrompt("a")
        voice.waiting()
        assertEquals(emptyList<String>(), said)
        voice.speakingStopped()
        looper.idleFor(Duration.ofMillis(350))
        assertEquals(1, stt.starts.size)
        // Only for that card: the next one is prompted again.
        voice.stop()
        voice.waiting()
        assertEquals(1, said.size)
    }

    @Test fun aStoppedListeningsLateWordsAnswerNothing() {
        wait(listOf(card("a")))
        voice.stop()
        assertEquals("nothing to cancel", 0, stt.cancels)
        voice.waiting()
        val first = stt.last
        voice.stop()
        assertEquals(1, stt.cancels)
        assertNull(state.value.cardHearing)
        assertEquals(false, wakePaused)
        first.onFinal("yes")
        first.onError(SpeechToText.Reason.NO_SPEECH, "x")
        first.onEndOfSpeech()
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(emptyList<String>(), notices)
        assertNull(state.value.cardHearing)
        // A new listening: the old one's words still answer nothing, the new one's do.
        voice.micPressed()
        assertEquals(2, stt.starts.size)
        first.onFinal("yes")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(Phase.LISTENING, state.value.cardHearing)
        stt.last.onFinal("no")
        idle()
        assertEquals(listOf("confirm a false"), answers)
    }

    @Test fun silenceOrAnErrorEndsTheListeningWithANotice() {
        wait(listOf(card("a")))
        voice.waiting()
        stt.last.onError(SpeechToText.Reason.NO_SPEECH, "nothing heard")
        idle()
        assertEquals(listOf(hint), notices)
        assertNull(state.value.cardHearing)
        assertEquals(false, wakePaused)
        voice.micPressed()
        stt.last.onError(SpeechToText.Reason.MIC, "Another app is using the microphone.")
        idle()
        assertEquals(listOf(hint, "Another app is using the microphone."), notices)
        assertEquals(emptyList<String>(), answers)
    }

    @Test fun theMicrophoneOpensOnlyWhileTheCardWaitsInAnOpenPanelAndYouAreTalkingToRobot() {
        // Typed: no spoken replies, no spoken question, opened from Robot's app.
        spokenTurn = false
        wait(listOf(card("a")))
        voice.waiting()
        assertEquals(0, stt.starts.size)
        // A wake-word panel counts as talking to Robot.
        screen.start(ShowSource.WAKE, 0)
        voice.waiting()
        assertEquals(1, stt.starts.size)
        voice.stop()
        // The panel closed, no card waits any more, or the turn isn't waiting on one: nothing listens.
        shown = false
        voice.waiting()
        voice.micPressed()
        shown = true
        wait(listOf(card("a", ActionStatus.DONE)))
        voice.waiting()
        voice.micPressed()
        wait(listOf(card("a")))
        state.update { it.copy(phase = Phase.THINKING) }
        voice.micPressed()
        assertEquals(1, stt.starts.size)
        // Already listening: not twice.
        wait(listOf(card("a")))
        voice.micPressed()
        voice.micPressed()
        assertEquals(2, stt.starts.size)
        voice.stop()
        // No speech recognizer: the waiting card doesn't try; the mic says why.
        stt.available = false
        voice.waiting()
        voice.micPressed()
        assertEquals(2, stt.starts.size)
        assertEquals(listOf(PanelStrings.noVoiceInput().render(Langs.EN)), notices)
    }

    @Test fun aRoutineCardOnlyATapAnswersTakesNoSpokenYesButANo() {
        tapOnly = "r" to "Tap Run to run it."
        wait(listOf(card("r")), speak = true)
        assertTrue(voice.answer("yes", spoken = true))
        assertTrue(voice.answer("yes", spoken = false))
        assertEquals(emptyList<String>(), answers)
        assertEquals(listOf("Tap Run to run it.", "Tap Run to run it."), notices)
        assertEquals(listOf("Tap Run to run it.", "Tap Run to run it."), plain)
        assertTrue(voice.answer("no", spoken = true))
        assertEquals(listOf("confirm r false"), answers)
        // Another card: a yes answers it.
        wait(listOf(card("s")))
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(listOf("confirm r false", "confirm s true"), answers)
    }

    @Test fun aCardThatNeedsATapSaysWhyAndACardWithOneChoiceTakesIt() {
        wait(listOf(card("who", tapFor = AskWhy.WHO)), speak = true)
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertEquals(listOf(TurnStrings.tapUnsure().render(Langs.EN)), notices)
        assertEquals(listOf(TurnStrings.tapUnsure().render(Langs.EN)), said)
        wait(listOf(card("two", choices = listOf("Mom, mobile", "Mom, home"))))
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(TurnStrings.tapOne().render(Langs.EN), notices.last())
        wait(listOf(card("share", personal = true)))
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        settings = settings.copy(voiceYesPersonal = true)
        assertTrue(voice.answer("yes", spoken = true))
        wait(listOf(card("one", choices = listOf("Mom, mobile"))))
        assertTrue(voice.answer("go ahead", spoken = true))
        assertEquals(listOf("confirm share true", "choose one 0"), answers)
        // No card waits: nothing to answer.
        wait(listOf(card("one", ActionStatus.DONE)))
        assertFalse(voice.answer("yes", spoken = true))
    }

    // fix-car-long-card: the car screen up and no panel. A spoken yes approves only what Robot has read out whole, the mic
    // waiting while it reads; a picture, a Termux command or over a minute aloud takes a tap; locked, nothing private is said.
    private val carTapLine = TurnStrings.carTap().render(Langs.EN)
    private fun message(id: String = "m") = UiAction(id, null, "Text Mom", ActionStatus.PENDING, null, body = "See you at six")
    private fun inTheCar(a: UiAction) {
        carQuiet = true
        wait(listOf(a), speak = true)
        voice.waiting()
        speaking = true
    }
    private fun readOutEnds() {
        speaking = false
        voice.speakingStopped()
        looper.idleFor(Duration.ofMillis(350))
    }

    @Test fun car_RobotReadsTheCardWholeAndAYesCountsOnlyAfter() {
        inTheCar(message())
        assertEquals(listOf("Text Mom\nSee you at six\n" + TurnStrings.sayYesOrNo().render(Langs.EN)), said)
        assertEquals("the mic waits while Robot reads", 0, stt.starts.size)
        // A yes heard another way while it reads (the car's button, the wake word) approves nothing and says nothing.
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertEquals(1, said.size)
        readOutEnds()
        assertEquals(1, stt.starts.size)
        stt.last.onFinal("yes")
        idle()
        assertEquals(listOf("confirm m true"), answers)
    }

    @Test fun car_cancelOrStopWhileItReadsDoesNothing() {
        inTheCar(message())
        assertTrue(voice.answer("cancel", spoken = true))
        assertEquals(listOf("confirm m false"), answers)
        answers.clear()
        // Stop (PanelController.stopGenerating declines the card): the read-out never counts as whole.
        inTheCar(message("n"))
        voice.stop()
        readOutEnds()
        assertEquals(0, stt.starts.size)
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertEquals(carTapLine, notices.last())
    }

    @Test fun car_aPictureTermuxOrOverAMinuteTakesATapNotAVoiceYes() {
        val kinds = listOf(
            message("pic").copy(picture = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)),
            message("cmd").copy(termux = app.heyrobot.ui.common.TermuxCardView("k", "rm -r x")),
            UiAction("rem", null, "Remind you at 5 pm", ActionStatus.PENDING, "word ".repeat(200)))
        for (a in kinds) {
            said.clear(); answers.clear(); notices.clear()
            inTheCar(a)
            assertEquals(a.id, listOf(carTapLine), said)
            val car = app.heyrobot.assistant.car.CarTurnLines.of(state.value)!!
            assertTrue(a.id, car.tapOnly && car.ui.ask!!.canYes)
            readOutEnds()
            stt.last.onFinal("yes")
            idle()
            assertEquals(a.id, emptyList<String>(), answers)
            assertEquals(a.id, carTapLine, notices.last())
            assertTrue(voice.answer("no", spoken = true))
            assertEquals(a.id, listOf("confirm ${a.id} false"), answers)
        }
    }

    @Test fun car_lockedNothingPrivateIsSaidAndAYesTakesATap() {
        carTrusted = false
        inTheCar(message())
        assertEquals(listOf(carTapLine), said)
        readOutEnds()
        stt.last.onFinal("yes")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertFalse(said.any { "See you at six" in it })
    }

    @Test fun car_withoutTheCarScreenNothingChanges() {
        wait(listOf(message()), speak = true)
        voice.waiting()
        assertEquals(listOf(TurnStrings.sayYesOrNo().render(Langs.EN)), said)
    }

    @Test fun car_theMicPressedWhileItReadsLeavesNoSilentYes() {
        inTheCar(message())
        // The mic stops the voice (PanelController.micPressed) and listens at once: the card wasn't read out whole.
        speaking = false
        voice.micPressed()
        stt.last.onFinal("yes")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(carTapLine, notices.last())
        assertEquals(carTapLine, said.last())
        // And every later yes says it too, never nothing.
        said.clear()
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(listOf(carTapLine), said)
        assertEquals(emptyList<String>(), answers)
    }

    @Test fun car_theMicPressedMidReadThenAnotherTryStillTakesATap() {
        // fix-car-long-card-c: words it can't use, then "Say yes or no." said to its end: the card still wasn't read out whole.
        inTheCar(message())
        speaking = false
        voice.micPressed()
        stt.last.onFinal("um")
        idle()
        speaking = true
        readOutEnds()
        stt.last.onFinal("yes")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(carTapLine, notices.last())
    }

    @Test fun car_aYesJustAfterTheReadOutStopsIsNeverSilent() {
        // fix-car-long-card-c: Robot has stopped talking, the 350 ms before it listens not yet over: a yes then says the tap line.
        inTheCar(message())
        speaking = false
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertEquals(carTapLine, notices.last())
    }

    @Test fun car_theVoiceCutOffMidReadIsNotReadWhole() {
        inTheCar(message())
        voice.voiceStopped()
        readOutEnds()
        stt.last.onFinal("yes")
        idle()
        assertEquals(emptyList<String>(), answers)
        assertEquals(carTapLine, notices.last())
    }

    @Test fun car_aTapOnlyCardKeepsItsMarkWhateverShowsItLater() {
        val pic = message("pic").copy(picture = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
        inTheCar(pic)
        speaking = false
        assertTrue(replies.pendingCard()!!.carTap)
        // The lock screen's button, a capture or trust lapsing: the same card shows in a turn that isn't the car's quiet one.
        carQuiet = false
        said.clear()
        voice.waiting()
        // fix-car-long-card-c: on the panel, its tap line doesn't say "car screen", and never "Say yes or no.".
        val panelLine = TurnStrings.cardTap().render(Langs.EN)
        assertEquals(listOf(panelLine), said)
        assertTrue(voice.answer("yes", spoken = true))
        assertEquals(emptyList<String>(), answers)
        assertEquals(panelLine, notices.last())
        assertEquals(panelLine, said.last())
        assertFalse(said.any { "car screen" in it })
        // The mark survives the card being shown again, and a no still declines it.
        replies.upsertAction("r0", pic)
        assertTrue(replies.pendingCard()!!.carTap)
        assertTrue(voice.answer("no", spoken = true))
        assertEquals(listOf("confirm pic false"), answers)
    }

    @Test fun car_aCardMadeOutsideTheCarIsNotMarked() {
        wait(listOf(message("pic").copy(picture = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))), speak = true)
        voice.waiting()
        assertFalse(replies.pendingCard()!!.carTap)
    }

    // fix-car-long-card-c: askToShare and "Try it here or ask" say their own words; in the car those are the read-out.
    private fun askedInTheCar(a: UiAction, choice: Boolean) {
        carQuiet = true
        wait(listOf(a), speak = true)
        if (choice) voice.choiceWaits(a.id, names, "claude") { silent++ }
        voice.saidPrompt(a.id)
        voice.waiting()
        speaking = true
    }

    /** fix-car-133: words said about another card aren't this one's read-out: it is read out whole. */
    @Test fun car_aPromptSaidForAnotherCardDoesNotCountForThisOne() {
        carQuiet = true
        wait(listOf(message("m")), speak = true)
        voice.saidPrompt("other")
        voice.waiting()
        assertEquals(1, said.size)
    }

    @Test fun car_theChoiceCardIsAskedOnceAndAskingTheHelperCountsOnlyOnceItIsSaid() {
        for ((words, id) in listOf("ask Claude" to "c", "demande à Claude" to "f")) {
            said.clear(); answers.clear()
            askedInTheCar(card(id), choice = true)
            assertEquals(words, emptyList<String>(), said)
            assertEquals(words, 0, stt.starts.size - (if (id == "f") 1 else 0))
            // Still asking (heard by the car's button or the wake word): nothing is picked, nothing said.
            assertTrue(voice.answer(words, spoken = true))
            assertEquals(words, emptyList<String>(), answers)
            assertEquals(words, emptyList<String>(), said)
            readOutEnds()
            stt.last.onFinal(words)
            idle()
            assertEquals(words, listOf("confirm $id true"), answers)
            voice.choiceDone()
        }
    }

    @Test fun car_theChoiceCardCutOffTakesATapToAskTheHelperButHereStillWorks() {
        for ((words, here) in listOf("ask Claude" to "here", "demande à Claude" to "ici")) {
            answers.clear(); notices.clear()
            askedInTheCar(card("c"), choice = true)
            voice.voiceStopped()
            readOutEnds()
            stt.last.onFinal(words)
            idle()
            assertEquals(words, emptyList<String>(), answers)
            assertEquals(words, carTapLine, notices.last())
            assertTrue(voice.answer(here, spoken = true))
            assertEquals(words, listOf("confirm c false"), answers)
            voice.choiceDone()
        }
    }

    @Test fun car_askToSharesOwnWordsAreItsReadOutNeverSaidTwice() {
        for ((words, id) in listOf("yes" to "m", "oui" to "n")) {
            said.clear(); answers.clear()
            askedInTheCar(message(id), choice = false)
            assertEquals(words, emptyList<String>(), said)
            assertTrue(voice.answer(words, spoken = true))
            assertEquals(words, emptyList<String>(), answers)
            readOutEnds()
            stt.last.onFinal(words)
            idle()
            assertEquals(words, listOf("confirm $id true"), answers)
        }
    }

    // fix-car-long-card-d: askToShare names the helper, the app on screen and the kinds of personal content: on a car screen
    // that isn't trusted it says none of it, and the card gets the tap line every other card gets there, in English and French.
    @Test fun car_askToShareSaysNothingOfItsOwnOnAnUntrustedCarScreen() {
        for (langs in listOf(Langs.EN, Langs.of(app.heyrobot.core.i18n.Lang.FR))) {
            sayIn = langs; said.clear(); answers.clear()
            carQuiet = true; carTrusted = false
            assertFalse(voice.ownWordsAloud)
            wait(listOf(message("s")), speak = true)
            voice.waiting()
            assertEquals(listOf(TurnStrings.carTap().render(langs)), said)
            readOutEnds()
            stt.last.onFinal(if (langs == Langs.EN) "yes" else "oui")
            idle()
            assertEquals(emptyList<String>(), answers)
        }
        sayIn = Langs.EN
        carTrusted = true
        assertTrue(voice.ownWordsAloud)
        carQuiet = false; carTrusted = false
        assertTrue(voice.ownWordsAloud)
    }

    /**
     * fix-143-tim-l (check-fix-143-tim-k 1): a text card's words are its contact's name only, never its summary's "in", « dans »
     * or app: with a text card to Sam waiting, a new ask runs (the card declined) and a question about Sam or the text waits.
     */
    @Test fun aTextCardsWordsAreItsContactsNameOnly() {
        val wake = RobotSettings().wakeTexts
        val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
        val sam = TextTarget("Sam", "+15555550142", "+1 555-0142", "Messages", TextVia.SMS)
        fun made(langs: Langs, target: TextTarget): UiAction {
            val a = Action.SendText(target.name ?: "555-0142", "On my way", target)
            val c = app.heyrobot.core.Card("t", a.tool, a.summary().render(langs), ActionStatus.PENDING, null, a, body = a.message)
            // As PanelController's card() makes it.
            return UiAction(c.id, c.tool, c.summary, c.status, c.detail, body = c.body, name = c.name)
        }
        val en = made(Langs.EN, sam)
        val enFr = made(fr, sam)
        for (q in listOf("Read me the weather in Halifax", "Hey Robot, read me the weather in Halifax"))
            assertTrue("runs: $q", CardAnswer.newAsk(q, wake, PanelCardVoice.cardWords(en)))
        for (q in listOf("Lis-moi la météo dans ma ville", "Hey Robot, lis-moi la météo dans ma ville"))
            assertTrue("runs: $q", CardAnswer.newAsk(q, wake, PanelCardVoice.cardWords(enFr)))
        for (q in listOf("What did you write to Sam?", "Hey Robot, what did you write to Sam?"))
            assertFalse("waits: $q", CardAnswer.newAsk(q, wake, PanelCardVoice.cardWords(en)))
        for (q in listOf("Qu'est-ce que t'as écrit à Sam ?", "Hey Robot, qu'est-ce que t'as écrit à Sam ?"))
            assertFalse("waits: $q", CardAnswer.newAsk(q, wake, PanelCardVoice.cardWords(enFr)))
        val number = made(Langs.EN, TextTarget(null, "+15555550142", "+1 555-0142", "Messages", TextVia.SMS))
        assertEquals("a number only: the number, never the app", listOf("555-0142"), PanelCardVoice.cardWords(number))
    }

    @Test fun car_thePanelTapLineInFrench() {
        assertEquals("Celle-là se confirme d’une touche sur la carte.", TurnStrings.cardTap().render(Langs.of(app.heyrobot.core.i18n.Lang.FR)))
    }

    @Test fun car_theTapLineInFrench() {
        assertEquals("Celle-là se confirme d’une touche. Elle est sur l’écran de l’auto.",
            TurnStrings.carTap().render(Langs.of(app.heyrobot.core.i18n.Lang.FR)))
    }
}
