package app.heyrobot.ui.guide

import app.heyrobot.R
import app.heyrobot.core.ChatOnly
import app.heyrobot.core.RoutineCommand
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.ToolName
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkRouter
import app.heyrobot.l10n.L10nFiles
import java.time.ZonedDateTime
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-mkt-1 M-1.1 (docs/plans/2.0-marketable.md): page 2 of the setup guide gives things to say that reach the three areas
 * 2.0 is sold on, a calendar read, a reminder and a request to a paired Robot, in English and in French, each routed as it
 * reads. An example's words are the quoted parts of its `say` line as the page shows it: values/ in English, values-fr-rCA/ in
 * French for the examples that have French words ([Example.fr] set). Each goes through the entry point its area's own tests
 * use: RoutineRouter for a reminder (DatedReminderTest: a dated one, RemindOn, an event with an alert), LinkRouter for a
 * paired Robot (LinkRouterTest; here anyone you name, as Sam or Marie-Ève, is paired), and for the calendar ChatOnly.actionAsked, the words that
 * ask for read_calendar (ChatOnlyTest), since the read itself is the model's tool call.
 * Fails on the base: EXAMPLES holds meeting, interpreter, memory, messages, brief, screen, web, termux, car and helper, so no
 * example's words reach a reminder, the calendar or Robot to Robot, in either language.
 */
class GuideExamplesTest {
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")

    private fun english() = EXAMPLES.flatMap { GuideWords.said(GuideWords.text("values", it.say)) }
    private fun french() = EXAMPLES.filter { it.fr != null }.flatMap { GuideWords.said(GuideWords.text("values-fr-rCA", it.say)) }

    private val reminder: (String) -> Boolean = { RoutineRouter.route(it, now) is RoutineCommand.RemindOn }
    private val calendar: (String) -> Boolean = { ChatOnly.actionAsked(it) == ToolName.READ_CALENDAR }
    private val robotToRobot: (String) -> Boolean = { LinkRouter.route(it, now, paired = GuideWords.paired) is LinkCommand.Ask }

    // M-1.1, a reminder. Fails on the base: no example on page 2 sets one (RemindOn), in English or French.
    @Test fun pageTwoSetsAReminderInEnglish() = reaches("a reminder", english(), reminder)
    @Test fun pageTwoSetsAReminderInFrench() = reaches("a reminder", french(), reminder)

    // M-1.1, the calendar. Fails on the base: no example on page 2 reads your calendar (read_calendar).
    @Test fun pageTwoReadsYourCalendarInEnglish() = reaches("your calendar", english(), calendar)
    @Test fun pageTwoReadsYourCalendarInFrench() = reaches("your calendar", french(), calendar)

    // M-1.1, Robot to Robot. Fails on the base: no example on page 2 asks a paired Robot anything (LinkCommand.Ask).
    @Test fun pageTwoAsksAPairedRobotInEnglish() = reaches("a paired Robot", english(), robotToRobot)
    @Test fun pageTwoAsksAPairedRobotInFrench() = reaches("a paired Robot", french(), robotToRobot)

    private fun reaches(area: String, words: List<String>, routes: (String) -> Boolean) =
        assertTrue("no example on page 2 reaches $area; its words: $words", words.any(routes))
}

/** polish-mkt-1: the app's strings as Android shows them (L10nFiles), by folder ("values", "values-fr-rCA") and name or id. */
internal object GuideWords {
    private val cache = HashMap<String, Map<String, String>>()
    private val QUOTES = Regex("“([^”]+)”|«([^»]+)»")

    private fun all(dir: String): Map<String, String> = cache.getOrPut(dir) {
        val files = if (dir == "values") L10nFiles.englishFiles() else L10nFiles.frenchFiles()
        files.flatMap { L10nFiles.entries(dir, it) }.filter { it.kind == "string" }.associate { it.name to it.values.getValue("") }
    }

    /** Who counts as paired: anyone named by name (Sam, Uncle Bob, Marie-Ève), not "me" or "a helper". */
    val paired: (String) -> Boolean = { who -> who.split(' ', '-').all { it.firstOrNull()?.isUpperCase() == true } }

    fun name(id: Int): String = R.string::class.java.fields.first { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }.name
    fun text(dir: String, id: Int): String = text(dir, name(id))
    fun text(dir: String, name: String): String = all(dir)[name] ?: error("$dir: no string $name")

    /** The parts of [line] in quotes, “…” in English and « … » in French, as the guide writes words to say. */
    fun quoted(line: String): List<String> = QUOTES.findAll(line).map { m -> (m.groups[1] ?: m.groups[2])!!.value.trim() }.toList()

    /** The words to say in an example's line: its quoted parts, or the whole line when it has none. */
    fun said(line: String): List<String> = quoted(line).ifEmpty { listOf(line.trim()) }
}
