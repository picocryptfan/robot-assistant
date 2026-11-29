// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.conversation

import app.heyrobot.core.ConvMode
import app.heyrobot.core.ConversationCommand
import app.heyrobot.core.ConversationRouter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** conversation-idle-stop: the idle stop's line and silent notice, in English and French, name a way to start that works. */
class ConversationIdleStringsTest {
    private val dirs = listOf("values", "values-fr-rCA")

    private fun str(dir: String, name: String): String {
        val xml = File("src/main/res/$dir/strings_conversation.xml").readText()
        val v = Regex("""<string name="$name">([^<]*)</string>""").find(xml)?.groupValues?.get(1)
        assertNotNull("$dir/$name", v)
        return v!!.replace("&#160;", " ").replace("&#8239;", " ")
    }

    @Test fun thePhraseInTheNoticeStartsConversationModeAgain() {
        for (dir in dirs) {
            val phrase = str(dir, "conv_idle_phrase")
            // fix-conversation-idle-stop, M1: the wake phrase is the one your settings use, put in by the notice.
            assertTrue(dir, phrase.startsWith("%1\$s, "))
            assertEquals(dir, ConversationCommand.Start(ConvMode.TRANSCRIBE), ConversationRouter.route(phrase.replace("%1\$s", "Hey Robot"), running = false))
            assertEquals(dir, ConversationCommand.Start(ConvMode.TRANSCRIBE), ConversationRouter.route(phrase.removePrefix("%1\$s, "), running = false))
        }
    }

    @Test fun theLineAndNoticeSayHowLongAndHowToStartAgain() {
        for (dir in dirs) {
            for (n in listOf("conv_idle_notice", "conv_paused_notice")) assertTrue("$dir/$n", "%1\$d" in str(dir, n))
            for (n in listOf("conv_again_say", "conv_again_unlock")) assertTrue("$dir/$n", "%1\$s" in str(dir, n))
            assertTrue(dir, "%1\$d" in str(dir, "conv_idle_spoken"))
        }
        assertTrue("unlock" in str("values", "conv_again_unlock"))
        assertTrue("déverrouille" in str("values-fr-rCA", "conv_again_unlock"))
        assertEquals("Rien entendu depuis %1\$d minutes, alors j’ai arrêté d’écouter.", str("values-fr-rCA", "conv_idle_spoken"))
        assertTrue(str("values-fr-rCA", "conv_again_say").endsWith("dis « %1\$s »."))
    }

    // fix-conversation-idle-stop, M2: a paused session's microphone was already closed; its end says paused, not "microphone".
    @Test fun aPausedSessionsEndDoesntSayItTurnedTheMicrophoneOff() {
        assertTrue("Paused" in str("values", "conv_paused_notice"))
        assertFalse("microphone" in str("values", "conv_paused_notice"))
        assertTrue("En pause" in str("values-fr-rCA", "conv_paused_notice"))
        assertFalse("micro" in str("values-fr-rCA", "conv_paused_notice"))
    }

    // M1: with no wake phrase to say, the words name the Start button in each place they're read.
    @Test fun withoutAWakeWordItSaysToTapStart() {
        assertTrue("Start" in str("values", "conv_again_tap") && "Start" in str("values", "conv_again_tap_notice"))
        assertTrue("Démarrer" in str("values-fr-rCA", "conv_again_tap") && "Démarrer" in str("values-fr-rCA", "conv_again_tap_notice"))
    }

    // fix-conversation-idle-stop-b, M3: after a stop that saved lines the screen shows the saved card, not the start card;
    // its start button says Start too, so "tap Start" names a button that is there, locked or not, and after a restart.
    @Test fun theSavedCardsStartButtonIsTheStartTheWordsName() {
        val src = File("src/main/java/app/heyrobot/assistant/conversation/ConversationActivity.kt").readText()
        val saved = src.substringAfter("private fun SavedCard(").substringBefore("private fun pauseText(")
        assertTrue(saved.contains("onClick = onAgain, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.conv_start)) }"))
        val start = src.substringAfter("private fun StartCard(").substringBefore("private fun SavedCard(")
        assertTrue(start.contains("Text(stringResource(R.string.conv_start))"))
        assertEquals("Start", str("values", "conv_start"))
        assertEquals("Démarrer", str("values-fr-rCA", "conv_start"))
    }

    // fix-conversation-idle-stop-b, M4: with the wake word listening on, the microphone stays open: the words say
    // transcribing stopped, never that the microphone is off or that Robot stopped listening.
    @Test fun withTheWakeWordOnTheWordsDontSayTheMicrophoneIsOff() {
        for (n in listOf("conv_idle_notice_wake", "conv_idle_spoken_wake")) {
            assertTrue(n, "%1\$d" in str("values", n) && "%1\$d" in str("values-fr-rCA", n))
            assertTrue(n, "stopped transcribing" in str("values", n))
            assertFalse(n, "microphone" in str("values", n) || "listening" in str("values", n))
            assertTrue(n, "arrêté de transcrire" in str("values-fr-rCA", n))
            assertFalse(n, "micro" in str("values-fr-rCA", n) || "écouter" in str("values-fr-rCA", n))
        }
        val notices = File("src/main/java/app/heyrobot/assistant/conversation/ConversationService.kt").readText()
        assertTrue(notices.contains("IdleStop.Stopped.TRANSCRIBING -> R.string.conv_idle_notice_wake"))
        val session = File("src/main/java/app/heyrobot/assistant/conversation/ConversationSession.kt").readText()
        assertTrue(session.contains("== IdleStop.Stopped.TRANSCRIBING) R.string.conv_idle_spoken_wake"))
    }

    // fix-conversation-idle-stop-b, L5: the tap path's unlock words, in each place they're read.
    @Test fun theTapPathSaysToUnlockFirst() {
        for (n in listOf("conv_again_unlock_tap", "conv_again_unlock_tap_notice")) {
            assertTrue(n, "unlock your phone" in str("values", n) && "Start" in str("values", n))
            assertTrue(n, "déverrouille ton téléphone" in str("values-fr-rCA", n) && "Démarrer" in str("values-fr-rCA", n))
        }
        val notices = File("src/main/java/app/heyrobot/assistant/conversation/ConversationService.kt").readText()
        assertTrue(notices.contains("again.phrase == null && again.unlock ->"))
    }
}
