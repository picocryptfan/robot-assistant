// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.ContactPhone
import app.heyrobot.core.Person
import app.heyrobot.core.PhoneKind
import app.heyrobot.core.calls.CallerSource.CALENDAR
import app.heyrobot.core.calls.CallerSource.FILES
import app.heyrobot.core.calls.CallerSource.TEXTS
import app.heyrobot.core.files.FieldBy
import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileField
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FileSource
import app.heyrobot.core.files.FileState
import app.heyrobot.core.files.FilesSettings
import app.heyrobot.core.files.Provenance
import app.heyrobot.core.i18n.CallerStrings
import app.heyrobot.core.i18n.Fmt
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.messages.IncomingMessage
import app.heyrobot.core.messages.MessageApp
import app.heyrobot.core.messages.MessageThread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// caller-name-seen: design A's rules (docs/plans/caller-name-1.5.md, "A. What Robot found"), one test each.
class CallerNameTest {
    private val n = "+19025550148"
    private val key = "9025550148"
    private val day = 86_400_000L
    private val wall = 20_000L * day
    private val all = CallerName.scope(locked = false, someoneElse = false, textsOn = true, textsLocked = false, keyguard = false)
    private val sam = Person("p1", "Sam Leblanc", phones = listOf(ContactPhone("(902) 555-0148", PhoneKind.MOBILE, "")))

    private fun src(s: CallerSource, vararg c: CallerClue): Pair<CallerSource, () -> List<CallerClue>> = s to { c.toList() }
    private fun find(vararg s: Pair<CallerSource, () -> List<CallerClue>>, scope: CallerScope = all, verified: CallerVerification = CallerVerification.PASSED, people: List<Person> = emptyList()) =
        CallerName.find(n, verified, s.toList(), scope, now = { 0L }, wall = wall, people = { people })
    private fun from(text: String, at: Long = wall - day) = CallerClue(TEXTS, text, at, from = n)
    private fun text(text: String, at: Long = wall - day, me: Boolean = false) = CallerClue(TEXTS, text, at, from = "+19025550101", fromMe = me)
    private fun event(title: String, location: String? = null, at: Long = wall + day) =
        CallerClues.calendar(listOf(CalendarEvent(at, at + 3_600_000L, false, title, location))).single()
    private fun file(name: String?, body: String, merchant: String? = null, at: Long = wall - 30 * day) =
        CallerClue(FILES, listOfNotNull(merchant, body).joinToString("\n"), at, title = name, merchant = merchant)
    private fun seen(f: CallerFound?) = f as CallerFound.Seen
    private fun quote(vararg s: Pair<CallerSource, () -> List<CallerClue>>) = seen(find(*s)).quote

    /** Rule 1: the number on 10 digits with digit boundaries; never inside a longer run, an account or order number. */
    @Test fun tenDigitsWithBoundaries() {
        listOf("Call 902-555-0148 today", "(902) 555-0148", "+1 902 555 0148", "902.555.0148", "1-902-555-0148", "tel:9025550148", "902 555-0148.")
            .forEach { assertEquals(it, 1, CallerName.matches(it, key).size) }
        listOf("555-0148", "acct 4419025550148", "9025550148123", "order #9025550148", "A9025550148", "ref 1234 902 555 0148", "613-555-0148", "902-555-01489")
            .forEach { assertTrue(it, CallerName.matches(it, key).isEmpty()) }
        assertEquals(key, CallerName.ten("1 (902) 555-0148"))
        assertNull(CallerName.ten("+44 20 7946 0958"))
        assertNull(CallerName.ten("555-0148"))
        assertNull(CallerName.ten(null))
        assertNull(find(src(TEXTS, text("Your account 4419025550148 is due"), text("Call 613-555-0148 or 555-0148"))))
        assertNull(CallerName.find("555-0148", CallerVerification.PASSED, listOf(src(CALENDAR, event("Dentist 555-0148"))), all, { 0L }, wall))
    }

    /** fix-caller-name-seen-c (review-caller-name-seen-b, High 1): an event marked private gives nothing, title or place. */
    @Test fun privateEventsShowNothing() {
        val at = wall + day
        val therapy = CallerClues.calendar(listOf(CalendarEvent(at, at + 3_600_000L, false, "Therapy", "902-555-0148", private = true)))
        assertTrue(therapy.isEmpty())
        assertNull(find(CALENDAR to { therapy }))
        assertTrue(find(src(CALENDAR, event("Dentist", "902-555-0148"))) != null)
    }

    /** fix-caller-name-seen-c (review-b, Low 3): a label before a "?", "!" or line break isn't this number's. */
    @Test fun labelStopsAtASentenceOrLineEnd() {
        listOf("Questions about your invoice? 902-555-0148", "Une question sur ta facture ? 514 et 902-555-0148",
            "Invoice\n902-555-0148", "Pay your account! 902-555-0148", "Invoice 12\r\nCall 902-555-0148")
            .forEach { assertEquals(it, 1, CallerName.matches(it, key).size) }
        listOf("Invoice #: 9025550148", "Account no. 9025550148", "Facture 9025550148").forEach { assertTrue(it, CallerName.matches(it, key).isEmpty()) }
    }

    /** fix-caller-name-seen-c (review-b, Low 4): a run ends after the number's 10th digit (11th after a 1), never joining the next sentence. */
    @Test fun runEndsWithTheNumber() {
        listOf("Call 902-555-0148. 3 bedrooms", "902 555 0148 9 to 5", "1 902 555 0148 2 lines", "+1 902-555-0148. 4 rooms",
            "902 - 555 - 0148", "1 - 902 - 555 - 0148", "(902) 555-0148", "Room 5 - 902 555 0148 4")
            .forEach { assertEquals(it, 1, CallerName.matches(it, key).size) }
        listOf("902-555-01489", "9025550148123", "ref 1234 902 555 0148", "acct 441 902 555 0148")
            .forEach { assertTrue(it, CallerName.matches(it, key).isEmpty()) }
        val f = find(src(TEXTS, from("Call 902-555-0148. 3 bedrooms, 2 baths")))
        assertTrue(f.toString(), (f as CallerFound.Seen).quote.contains("3 bedrooms"))
    }

    /** fix-caller-name-seen-d (review-c, Low 2): past the 10th digit a lone "-" or "." then a digit continues the run. */
    @Test fun longerRunPastTheTenthDigit() {
        listOf("902-555-0148-22", "902.555.0148.7", "Call 1-902-555-0148-5 now", "(902) 555-0148.12", "+1 902 555 0148-3")
            .forEach { assertTrue(it, CallerName.matches(it, key).isEmpty()) }
        listOf("902-555-0148 - 22", "902.555.0148. 7 rooms", "902-555-0148-", "902-555-0148.", "Call 902-555-0148 22 times")
            .forEach { assertEquals(it, 1, CallerName.matches(it, key).size) }
    }

    /** Rule 2: a text from the number, then the calendar, then Robot Files, then another text; "+3 more". */
    @Test fun placeOrder() {
        val f = from("Hi, this is Kevin from Atlantic Roofing.")
        val e = event("Furnace service 902-555-0148")
        val fi = file("Bay Heating invoice", "Bay Heating 902-555-0148")
        val t = text("the guy from Bayview Lawn Care, call him at 902-555-0148")
        val every = seen(find(src(TEXTS, t, f), src(CALENDAR, e), src(FILES, fi)))
        assertEquals(CallerPlace.TEXT_FROM, every.place)
        assertEquals(3, every.more)
        assertEquals(CallerPlace.CALENDAR, seen(find(src(TEXTS, t), src(CALENDAR, e), src(FILES, fi))).place)
        assertEquals(CallerPlace.FILE, seen(find(src(TEXTS, t), src(FILES, fi))).place)
        assertEquals(CallerPlace.TEXT, seen(find(src(TEXTS, t))).place)
        // Within a place: the newest text from the number (the plan's "Decided" section), the event nearest today, the
        // newest file, the newest text.
        assertEquals("Thanks!", quote(src(TEXTS, from("Thanks!", at = wall - day), from("Hi, this is Kevin", at = wall - 2 * day))))
        assertEquals("Near", quote(src(CALENDAR, event("Far 902-555-0148", at = wall + 30 * day), event("Near 902-555-0148", at = wall - 2 * day),
            event("Old 902-555-0148", at = wall - 60 * day))))
        assertEquals("New", quote(src(FILES, file("Old", "902-555-0148", at = wall - 90 * day), file("New", "902-555-0148", at = wall - 3 * day))))
        assertEquals("New note", quote(src(TEXTS, text("Old note 902-555-0148", at = wall - 5 * day), text("New note 902-555-0148", at = wall - day))))
    }

    /** Rule 3: quotes cut at a word to 70 characters, the number left out (in any form). */
    @Test fun quotesCutAtAWordWithoutTheNumber() {
        val long = "Hi, this is Kevin from Atlantic Roofing. Quote for the shingles is ready, call me back at 902-555-0148 anytime"
        assertEquals("Hi, this is Kevin from Atlantic Roofing. Quote for the shingles is…", quote(src(TEXTS, from(long))))
        val bare = quote(src(TEXTS, from("Kevin here, 902-555-0148 or 555-0148 after 5")))
        assertEquals("Kevin here, or after 5", bare)
        assertEquals("…guy from Bayview Lawn Care, call him at … after supper on weekdays…",
            quote(src(TEXTS, text("Talked to the neighbour, she says the guy from Bayview Lawn Care, call him at 902-555-0148 after supper on weekdays please"))))
        // An event: its title, else its location; a file: its name, else its merchant, else the 8 words before.
        assertEquals("Furnace service – Bay Heating", quote(src(CALENDAR, event("Furnace service – Bay Heating", "12 Water St, 902-555-0148"))))
        assertEquals("Bay Heating office", quote(src(CALENDAR, event("902-555-0148", "Bay Heating office"))))
        assertEquals("Bay Heating invoice", quote(src(FILES, file("Bay Heating invoice", "Total 120.00 Call 902-555-0148", merchant = "Bay Heating"))))
        assertEquals("Bay Heating", quote(src(FILES, file(null, "Total 120.00 Call 902-555-0148", merchant = "Bay Heating"))))
        assertEquals("…for the furnace, questions to the service desk",
            quote(src(FILES, file(null, "Warranty for the furnace, questions to the service desk 902-555-0148"))))
        // Nothing but the number: nothing to say.
        assertNull(find(src(TEXTS, text("902-555-0148"))))
        listOf(long, "x ".repeat(80), "a".repeat(200)).forEach { assertTrue(CallerName.cut(it).length <= CallerName.QUOTE_MAX) }
    }

    /** Rule 4: a text's sender is never named, not even the name its app gave. */
    @Test fun senderNeverNamed() {
        val m = IncomingMessage("i1", MessageApp.CHEOGRAM, "c", "Kevin Roofing", n, "ok see you Tuesday", wall - day, false, true)
        val thread = MessageThread(MessageApp.CHEOGRAM, "c", "k", "Kevin Roofing", false, listOf(m), null, null, null, wall)
        val f = seen(find(src(TEXTS, *CallerClues.texts(listOf(thread)).toTypedArray())))
        assertEquals(CallerPlace.TEXT_FROM, f.place)
        assertEquals("ok see you Tuesday", f.quote)
        val shown = CallerShow.title(f).en() + CallerShow.text(f, ZoneOffset.UTC).en() + CallerShow.text(f, ZoneOffset.UTC).render(Langs.of(Lang.FR))
        assertFalse(shown.contains("Kevin"))
    }

    /**
     * Rule 5: a failed number verification shows nothing, a confirmed People entry included; not verified (a carrier that
     * passes on no result) shows (fix-caller-name-seen-b: the plan's rule; 0dbb917a6 showed only on PASSED).
     */
    @Test fun failedShowsNothingNotVerifiedShows() {
        val e = src(CALENDAR, event("Dentist 902-555-0148"))
        assertNotNull(find(e))
        assertNull(find(e, verified = CallerVerification.FAILED))
        assertNull(find(e, verified = CallerVerification.FAILED, people = listOf(sam)))
        assertEquals(CallerPlace.CALENDAR, seen(find(e, verified = CallerVerification.NOT_VERIFIED)).place)
        assertEquals(CallerFound.Person("Sam Leblanc"), find(e, verified = CallerVerification.NOT_VERIFIED, people = listOf(sam)))
    }

    /** fix-caller-name-seen-b: a 10-digit run just after an account, order or other number's label isn't the number. */
    @Test fun labelledNumbersAreNotTheNumber() {
        listOf("Votre compte 9025550148 est à jour", "Account no. 9025550148 monthly statement", "Order number: 902-555-0148",
            "Invoice #: 9025550148", "Policy 9025550148", "Member no 9025550148",
            "Numéro de compte : 9025550148", "Commande n° 9025550148", "Facture 9025550148", "Réf. 9025550148", "Carte de membre 9025550148")
            .forEach { assertTrue(it, CallerName.matches(it, key).isEmpty()) }
        listOf("My number is 9025550148", "Phone no. 902-555-0148", "Son numéro est 9025550148", "Account manager: Sam, 902-555-0148",
            "Facture de Plomberie Bouchard, 902-555-0148").forEach { assertEquals(it, 1, CallerName.matches(it, key).size) }
        assertNull(find(src(TEXTS, text("Votre compte 9025550148 est à jour, solde 0,00$")), src(FILES, file("statement.pdf", "Account no. 9025550148 monthly statement"))))
    }

    /** fix-caller-name-seen-b: the newest text from the number is quoted, and "+N more" counts other places, not texts. */
    @Test fun newestTextFromAndMoreCountsPlaces() {
        val texts = (1..20).map { from("Flash sale $it at Atlantic Mattress", at = wall - it * day) }.toTypedArray()
        val f = seen(find(src(TEXTS, *texts)))
        assertEquals("Flash sale 1 at Atlantic Mattress", f.quote)
        assertEquals(0, f.more)
        val e = event("Furnace service 902-555-0148")
        val g = seen(find(src(TEXTS, *texts, text("call him at 902-555-0148"), text("or 902-555-0148")), src(CALENDAR, e, event("Again 902-555-0148"))))
        assertEquals(2, g.more)
    }

    /** fix-caller-name-seen-b: without the contacts permission a contact can't be told apart, so nothing shows. */
    @Test fun noContactsPermissionShowsNothing() {
        assertTrue(CallerName.inContacts(granted = false) { false })
        assertTrue(CallerName.inContacts(granted = true) { null })
        assertTrue(CallerName.inContacts(granted = true) { throw SecurityException() })
        assertTrue(CallerName.inContacts(granted = true) { true })
        assertFalse(CallerName.inContacts(granted = true) { false })
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(src(CALENDAR, event("Dentist 902-555-0148"))), all, { 0L }, wall,
            known = { CallerName.inContacts(granted = false) { false } }, people = { listOf(sam) }))
    }

    /** fix-caller-name-seen-b: a lock screen showing, secure or swipe, gives nothing, People and texts allowed included. */
    @Test fun keyguardShowsNothing() {
        for (locked in listOf(true, false)) for (lk in listOf(true, false)) {
            val s = CallerName.scope(locked, someoneElse = false, textsOn = true, textsLocked = lk, keyguard = true)
            assertTrue(s.sources.isEmpty())
            assertFalse(s.people)
            assertNull(find(src(CALENDAR, event("Dentist 902-555-0148")), src(TEXTS, from("Hi, Kevin here")), scope = s, people = listOf(sam)))
        }
    }

    /** Rule 6: nothing on the lock screen, whatever the lock (the notice's side: CallerNameServiceTest). */
    @Test fun nothingOnTheLockScreen() {
        for (locked in listOf(true, false)) for (other in listOf(true, false)) for (on in listOf(true, false)) for (lk in listOf(true, false)) for (kg in listOf(true, false))
            assertFalse(CallerName.scope(locked, other, on, lk, kg).onLockScreen)
    }

    /** Rule 7: a contact's number, a text you sent and travel mode's hidden drawers show nothing. */
    @Test fun contactSentAndHiddenDrawerShowNothing() {
        var read = false
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(CALENDAR to { read = true; listOf(event("Dentist 902-555-0148")) }), all, { 0L }, wall, known = { true }))
        assertFalse(read)
        assertNull(find(src(TEXTS, text("Bay Heating 902-555-0148", me = true))))
        val mine = IncomingMessage("i2", MessageApp.CHEOGRAM, "c", null, n, "Bay Heating, right?", wall - day, false, true, fromMe = true)
        assertNull(find(src(TEXTS, *CallerClues.texts(listOf(MessageThread(MessageApp.CHEOGRAM, "c", "k", null, false, listOf(mine), null, null, null, wall))).toTypedArray())))
        fun entry(id: Char, name: String, drawer: String) = FileEntry(FileId.of(id.toString().repeat(32))!!, name, FileKind.BILL, FileState.FILED,
            Provenance(FileSource.SHARE, wall - day, 10L), named = true, drawer = drawer, text = "Call 902-555-0148",
            fields = mapOf("merchant" to "Clinic").mapValues { FileField(it.value, FieldBy.READ) })
        val travel = FilesSettings(travel = true, hidden = setOf("medical"))
        val clues = CallerClues.files(listOf(entry('1', "Clinic note", "medical"), entry('2', "Hydro bill", "bills")), travel)
        assertEquals(listOf("Hydro bill"), clues.map { it.title })
        assertEquals("Hydro bill", quote(src(FILES, *clues.toTypedArray())))
        assertTrue(CallerClues.files(listOf(entry('1', "Clinic note", "medical")), FilesSettings.CLOSED).isEmpty())
    }

    /** Only a confirmed People entry holding the number on 10 digits shows as a name. */
    @Test fun confirmedPeopleOnly() {
        val e = src(CALENDAR, event("Dentist 902-555-0148"))
        val named = find(e, people = listOf(sam))
        assertEquals(CallerFound.Person("Sam Leblanc"), named)
        assertEquals("Sam Leblanc", CallerShow.title(named!!).en())
        assertEquals(CallerStrings.fromPeople().en(), CallerShow.text(named, ZoneOffset.UTC).en())
        // Written without its area code: unsure, so nothing. Another area code: not this number.
        assertNull(find(e, people = listOf(sam.copy(phones = listOf(ContactPhone("555-0148", PhoneKind.MOBILE, ""))))))
        assertEquals(CallerPlace.CALENDAR, seen(find(e, people = listOf(sam.copy(phones = listOf(ContactPhone("613-555-0148", PhoneKind.MOBILE, "")))))).place)
        // Learned from a notification (the sender chose the name): never a name, the places still show.
        val learned = sam.copy(confirmed = false)
        assertNull(find(people = listOf(learned)))
        assertEquals(CallerPlace.TEXT_FROM, seen(find(src(TEXTS, from("Hi, it's me")), people = listOf(learned))).place)
        // People can't be read: nothing.
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(e), all, { 0L }, wall, people = { error("damaged") }))
    }

    /** fix-caller-name-d's lock rule, kept: locked, no Files and texts only when allowed; someone else's lock, nothing. */
    @Test fun locked() {
        val cal = event("Coastal Plumbing 902-555-0148")
        val locked = CallerName.scope(locked = true, someoneElse = false, textsOn = true, textsLocked = false, keyguard = false)
        assertEquals(setOf(CALENDAR), locked.sources)
        val f = seen(find(src(CALENDAR, cal), src(FILES, file("Bay Heating quote", "902-555-0148")), src(TEXTS, from("Bay Heating here")), scope = locked))
        assertEquals(CallerPlace.CALENDAR, f.place)
        assertEquals(0, f.more)
        assertTrue(TEXTS in CallerName.scope(locked = true, someoneElse = false, textsOn = true, textsLocked = true, keyguard = false).sources)
        assertFalse(TEXTS in CallerName.scope(locked = false, someoneElse = false, textsOn = false, textsLocked = true, keyguard = false).sources)
        val other = CallerName.scope(locked = true, someoneElse = true, textsOn = true, textsLocked = true, keyguard = false)
        var people = false
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(src(CALENDAR, cal)), other, { 0L }, wall, people = { people = true; listOf(sam) }))
        assertFalse(people)
    }

    @Test fun timeLimit() {
        val cal = event("Coastal Plumbing 902-555-0148")
        var t = 0L
        val slow = CALENDAR to { t += CallerName.BUDGET_MS + 1; listOf(cal) }
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(slow), all, { t }, wall))
        var read = false
        t = 0L
        val late = FILES to { read = true; emptyList<CallerClue>() }
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(slow, late), all, { t }, wall))
        assertFalse(read)
        assertTrue(CallerName.BUDGET_MS < 5_000)
        // The clock starts with the call, so a slow contacts check counts too.
        t = 0L
        val quick = CALENDAR to { listOf(cal) }
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(quick), all, { t }, wall, start = 0L, known = { t += CallerName.BUDGET_MS + 1; false }))
        t = CallerName.BUDGET_MS + 1
        assertNull(CallerName.find(n, CallerVerification.PASSED, listOf(quick), all, { t }, wall, start = 0L))
        assertNotNull(CallerName.find(n, CallerVerification.PASSED, listOf(quick), all, { t }, wall, start = t))
    }

    @Test fun wordsInEnglishAndFrench() {
        val z = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 12)
        val d = LocalDate.of(2026, 11, 4)
        val f = CallerFound.Seen(CallerPlace.TEXT_FROM, d.atStartOfDay(z).toInstant().toEpochMilli(), "Hi, Kevin here", 2)
        assertEquals("This number texted you, ${Fmt.day(d, Lang.EN)}: “Hi, Kevin here” +2 more", CallerShow.text(f, z, today).en())
        val fr = Langs.of(Lang.FR)
        assertEquals("Robot a déjà vu ce numéro", CallerShow.title(f).render(fr))
        val frText = CallerShow.text(f, z, today).render(fr)
        assertTrue(frText, frText.startsWith("Ce numéro t") && Fmt.day(d, Lang.FR) in frText && "Hi, Kevin here" in frText && frText.endsWith("+2 autres"))
        assertTrue(CallerShow.text(f.copy(more = 1), z, today).render(fr).endsWith("+1 autre"))
        // Another year: the date says it, so an old number shows its age.
        val old = f.copy(place = CallerPlace.FILE, at = LocalDate.of(2024, 10, 2).atStartOfDay(z).toInstant().toEpochMilli(), more = 0)
        assertTrue(CallerShow.text(old, z, today).en().startsWith("Robot Files, filed ${Fmt.day(LocalDate.of(2024, 10, 2), Lang.EN)}, 2024: "))
        assertTrue("2024" in CallerShow.text(old, z, today).render(fr))
        assertEquals("Robot has seen this number", CallerShow.title(f).en())
    }

    @Test fun offByDefault() {
        assertFalse(CallerNameSettings().on)
        assertFalse(CallerNameSettings.fromJson(null).on)
        assertFalse(CallerNameSettings.fromJson("{oops").on)
        assertTrue(CallerNameSettings.fromJson(CallerNameSettings(on = true).toJson()).on)
    }

    @Test fun neverSaysWhatInLogs() {
        assertEquals("CallerClue(FILES)", CallerClue(FILES, "Bay Heating 902-555-0148", title = "quote.pdf").toString())
        assertEquals("CallerFound.Person", CallerFound.Person("Sam").toString())
        assertFalse(CallerFound.Seen(CallerPlace.TEXT, 0L, "Bay Heating", 1).toString().contains("Bay"))
    }
}
