// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.files

import app.heyrobot.core.ApprovalGate
import app.heyrobot.core.Approval
import app.heyrobot.core.AskWhy
import app.heyrobot.core.CardAnswer
import app.heyrobot.core.GateDecision
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.SafetyCards
import app.heyrobot.core.ToolName
import app.heyrobot.core.i18n.Arg
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.PhraseWire
import app.heyrobot.core.i18n.FilesStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * files-1.4-plan.md §7 (F10): spending answered by code (whole cents, per currency, totals to check left out and counted),
 * dates from fields only, reminders kept in the file's entry, subscriptions found by code, near-duplicates and clean-up
 * suggestions that never change anything, and the phrases that ask for them in English and Québec French.
 */
class FileMoneyTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 10, 22)
    private val en = Langs.of(Lang.EN)
    private val fr = Langs.of(Lang.FR)
    private val nb = ' '
    private var n = 0

    private fun file(kind: FileKind, fields: Map<String, String>, state: FileState = FileState.FILED, text: String = "", name: String = "",
        sha: String? = null, named: Boolean = false, tags: List<String> = emptyList(), damaged: Boolean = false, filing: Filing? = null,
        filedAt: Long? = null, drawer: String? = Drawers.of(kind, tags)): FileEntry {
        val i = FileId.of("%032x".format(++n))!!
        return FileEntry(i, name, kind, state, Provenance(FileSource.SHARE, at = 1_000L * n, size = 100, sha256 = sha ?: "%064x".format(n), filedBy = if (filedAt != null) FiledBy.ROBOT else null,
            filedAt = filedAt), drawer = if (state == FileState.FILED) drawer else null, fields = fields.mapValues { FileField(it.value, FieldBy.READ) },
            text = text, named = named, tags = tags, damaged = damaged, filing = filing)
    }

    @Test fun aMerchantMatchesWholeWordsOrTheirStart() {
        fun hit(name: String, q: String) = FileSpending.matches(receipt(name, "2026-08-01", "10.00"), SpendQuery(merchant = q), zone)
        assertFalse(hit("Singapore Airlines", "Gap"))
        assertTrue(hit("Gap Canada", "gap"))
        assertTrue(hit("Tim Hortons", "tim hortons"))
        assertTrue(hit("Tim Hortons", "hort"))
        assertFalse(hit("Tim Hortons", "ortons"))
        assertTrue(hit("Tim Horton's", "hortons"))
        assertTrue(hit("Wal-Mart", "walmart"))
        assertTrue(hit("McDonald's", "mcdonalds"))
        assertTrue(hit("L'Épicerie", "epicerie"))
    }

    /** fb16: the words you say apart, the receipt prints run together: these matched before whole words came in, and a miss makes a total low with no sign. */
    @Test fun aMerchantPrintedRunTogetherStillMatches() {
        fun hit(name: String, q: String) = FileSpending.matches(receipt(name, "2026-08-01", "10.00"), SpendQuery(merchant = q), ZoneOffset.UTC)
        assertTrue(hit("BESTBUY #123", "best buy"))
        assertTrue(hit("Walmart", "wal mart"))
        assertTrue(hit("TIMHORTONS", "tim hortons"))
        assertTrue(hit("McDonald's", "mc donalds"))
        // Still the start of the name, in order: not any two words, and no middle of a word.
        assertFalse(hit("BESTBUY #123", "buy best"))
        assertFalse(hit("Singapore Airlines", "gap air"))
        assertFalse(hit("BESTBUY #123", "st buy"))
    }

    private fun receipt(merchant: String, date: String, total: String, currency: String? = "CAD", vararg more: Pair<String, String>) =
        file(FileKind.RECEIPT, buildMap { put("merchant", merchant); put("date", date); put("total", total); currency?.let { put("currency", it) }; putAll(more) })

    private fun bill(merchant: String, date: String, total: String, due: String? = null, vararg more: Pair<String, String>) =
        file(FileKind.BILL, buildMap { put("merchant", merchant); put("date", date); put("total", total); put("currency", "CAD"); due?.let { put("due", it) }; putAll(more) })

    // ------------------------------------------------------------------ spending

    @Test fun aRefundComesOffItsCurrencysSpending() {
        val sale = receipt("Esso", "2026-09-03", "100.00")
        val back = receipt("Esso", "2026-09-05", "30.00", "CAD", "refund" to "yes")
        val us = receipt("Shell", "2026-09-06", "45.00", "USD", "refund" to "yes")
        val held = receipt("Esso", "2026-09-07", "9.00", "CAD", "refund" to "yes", "check" to "total")
        val q = SpendQuery(category = "fuel")
        val r = FileSpending.sum(FileIndex(listOf(sale, back, us, held)), q, zone = zone)
        assertEquals(7000L, r.byCurrency["CAD"])
        assertEquals(-4500L, r.byCurrency["USD"])
        assertEquals(3, r.files)
        assertEquals(1, r.check)
        assertEquals(2, r.refunds)
        val en = FileMoneyText.spending(q, r, today).render(Langs.of(Lang.EN))
        assertTrue(en, en.contains("after 2 refunds"))
        assertTrue(en, en.contains("-45.00"))
        val fr = FileMoneyText.spending(q, r, today).render(Langs.of(Lang.FR))
        assertTrue(fr, fr.contains("2\u00A0remboursements") || fr.contains("2 remboursements"))
        // A word in the merchant's name does nothing: only the field does.
        val depot = FileSpending.sum(FileIndex(listOf(receipt("Refund Depot", "2026-09-03", "10.00"))), SpendQuery(merchant = "refund depot"), zone = zone)
        assertEquals(1000L, depot.byCurrency["CAD"]); assertEquals(0, depot.refunds)
        // More back than spent: the amount is below zero, and the answer says why.
        val back2 = FileSpending.sum(FileIndex(listOf(back)), q, zone = zone)
        assertTrue(FileMoneyText.spending(q, back2, today).render(Langs.of(Lang.EN)).contains("more back"))
        // No refund: the answer is as it was.
        assertFalse(FileMoneyText.spending(q, FileSpending.sum(FileIndex(listOf(sale)), q, zone = zone), today).render(Langs.of(Lang.EN)).contains("refund"))
    }

    @Test fun aRefundIsntACharge() {
        // A bill's credit: not said as due, not a month of a subscription, not the near-copy of the sale it undoes.
        val credit = bill("Videotron", "2026-09-01", "20.00", "2026-10-01", "refund" to "yes", "currency" to "CAD")
        assertNull(FileMoneyText.amountOf(credit))
        assertEquals(true, FileTools.results(listOf(credit), zone)[0]["total_is_refund"])
        assertNull(FileTools.results(listOf(bill("Rogers", "2026-09-01", "50.00")), zone)[0]["total_is_refund"])
        val months = listOf("2026-06-01", "2026-07-01", "2026-08-01").map { bill("Rogers", it, "50.00") }
        assertEquals(1, FileSubscriptions.find(FileIndex(months), LocalDate.of(2026, 9, 2), zone = zone).size)
        val latest = bill("Rogers", "2026-09-01", "50.00", null, "refund" to "yes")
        assertEquals(5000L, FileSubscriptions.find(FileIndex(months + latest), LocalDate.of(2026, 9, 2), zone = zone).single().cents)
        assertEquals(months.last().id, FileSubscriptions.find(FileIndex(months + latest), LocalDate.of(2026, 9, 2), zone = zone).single().latest)
        val sold = receipt("Esso", "2026-09-03", "30.00")
        val undone = receipt("Esso", "2026-09-03", "30.00", "CAD", "refund" to "yes")
        assertFalse(FileCleanup.suggest(FileIndex(listOf(sold, undone)), LocalDate.of(2026, 9, 4), zone = zone).any { it.why == CleanupWhy.NEAR_DUPLICATE })
    }

    @Test fun spendingIsCodesSumInWholeCentsPerCurrency() {
        // 0.29 is 28.999999999999996 as a Double: three of them truncated to cents would give 86. Robot's sum is 87, exactly.
        val a = receipt("Esso", "2026-09-03", "0.29")
        val b = receipt("Shell", "2026-09-10", "0.29")
        val c = receipt("Ultramar", "2026-09-20", "0.29")
        val us = receipt("Shell", "2026-09-21", "45.00", "USD")
        val none = receipt("Irving", "2026-09-22", "10.15", null)
        val idx = FileIndex(listOf(a, b, c, us, none))
        val q = SpendQuery(category = "fuel", from = LocalDate.of(2026, 9, 1), to = LocalDate.of(2026, 9, 30))
        val r = FileSpending.sum(idx, q, zone = zone)
        assertEquals(mapOf("USD" to 4500L, null to 1015L, "CAD" to 87L), r.byCurrency)
        assertEquals(listOf("USD", null, "CAD"), r.byCurrency.keys.toList())
        assertEquals(5, r.files)
        assertEquals(0, r.check)
        // 1.15 is 114.99999999999999 cents as a Double.
        assertEquals(115L, FileSpending.sum(FileIndex(listOf(receipt("Esso", "2026-09-03", "1.15"))), SpendQuery(category = "fuel"), zone = zone).byCurrency["CAD"])
        val words = FileMoneyText.spending(q, r, today)
        assertEquals("You spent 45.00${nb}USD, 10.15 and \$0.87 on gas in September 2026, from 5 receipts.", words.render(en))
    }

    @Test fun totalsThatNeedCheckingAreLeftOutAndCounted() {
        val ok = receipt("Esso", "2026-09-03", "61.07")
        val check = receipt("Esso", "2026-09-04", "99.00", "CAD", "check" to "total")
        val held = file(FileKind.RECEIPT, mapOf("merchant" to "Esso", "date" to "2026-09-05", "total" to "12.00"), state = FileState.INBOX,
            filing = Filing(FilingStep.ASK, FilingWhy.TOTAL))
        val asking = file(FileKind.RECEIPT, mapOf("merchant" to "Esso", "date" to "2026-09-06", "total" to "13.00"), state = FileState.INBOX,
            filing = Filing(FilingStep.ASK, FilingWhy.FILE_THEM))
        val noTotal = file(FileKind.RECEIPT, mapOf("merchant" to "Esso", "date" to "2026-09-07"))
        val broken = file(FileKind.RECEIPT, mapOf("merchant" to "Esso", "date" to "2026-09-08", "total" to "5.00"), damaged = true)
        val idx = FileIndex(listOf(ok, check, held, asking, noTotal, broken))
        val q = SpendQuery(category = "fuel", from = LocalDate.of(2026, 9, 1), to = LocalDate.of(2026, 9, 30))
        val r = FileSpending.sum(idx, q, zone = zone)
        assertEquals(mapOf("CAD" to 6107L), r.byCurrency)
        assertEquals(1, r.files)
        // The flagged total, the one held in Inbox for its total, and the one without a total; never Ask me first's, never a damaged file.
        assertEquals(3, r.check)
        assertEquals("You spent \$61.07 on gas in September 2026, from 1 receipt. 3 totals need checking, so they're left out.", FileMoneyText.spending(q, r, today).render(en))
        assertEquals("Tu as dépensé 61,07$nb\$ en essence en septembre 2026, d’après 1 reçu. 3 totaux doivent être vérifiés, alors ils sont laissés de côté.",
            FileMoneyText.spending(q, r, today).render(fr))
    }

    @Test fun categoriesMerchantsAndKinds() {
        val esso = receipt("Esso", "2026-08-03", "40.00")
        val costco = receipt("Costco", "2026-08-14", "84.12")
        val costcoGas = receipt("Costco", "2026-08-15", "30.00", "CAD", "category" to "fuel")
        val hydro = bill("Hydro-Québec", "2026-08-20", "142.00")
        val idx = FileIndex(listOf(esso, costco, costcoGas, hydro))
        val aug = SpendQuery(from = LocalDate.of(2026, 8, 1), to = LocalDate.of(2026, 8, 31))
        assertEquals(mapOf("CAD" to 7000L), FileSpending.sum(idx, aug.copy(category = "fuel"), zone = zone).byCurrency)
        assertEquals(mapOf("CAD" to 11412L), FileSpending.sum(idx, aug.copy(merchant = "costco"), zone = zone).byCurrency)
        // Receipts only, unless the words say bills or the spending is on utilities.
        assertEquals(mapOf("CAD" to 15412L), FileSpending.sum(idx, aug, zone = zone).byCurrency)
        assertEquals(mapOf("CAD" to 14200L), FileSpending.sum(idx, aug.copy(category = "utilities"), zone = zone).byCurrency)
        assertEquals(mapOf("CAD" to 14200L), FileSpending.sum(idx, aug.copy(bills = true), zone = zone).byCurrency)
        val none = FileSpending.sum(idx, aug.copy(merchant = "vacation"), zone = zone)
        assertEquals(0, none.files)
        assertEquals("Robot found no receipts for that.", FileMoneyText.spending(aug, none, today).render(en))
    }

    @Test fun readingTheWordsAfterTheQuestion() {
        val aug = LocalDate.of(2026, 8, 1) to LocalDate.of(2026, 8, 31)
        fun r(s: String, fold: Boolean = true) = FileSpending.parse(if (fold) FilesRouter.fold(s) else s, s, today)!!
        assertEquals(SpendQuery(category = "fuel", from = aug.first, to = aug.second), r("on gas in August"))
        assertEquals(SpendQuery(category = "fuel", from = aug.first, to = aug.second), r("en essence en août"))
        assertEquals(SpendQuery(category = "groceries", from = LocalDate.of(2026, 9, 1), to = LocalDate.of(2026, 9, 30)), r("en épicerie le mois passé"))
        assertEquals(SpendQuery(merchant = "Costco", from = LocalDate.of(2026, 10, 1), to = today), r("at Costco this month"))
        assertEquals(SpendQuery(merchant = "Costco", from = LocalDate.of(2026, 10, 1), to = today), r("chez Costco ce mois-ci"))
        assertEquals(SpendQuery(merchant = "Canadian Tire", from = LocalDate.of(2026, 1, 1), to = LocalDate.of(2026, 12, 31)), r("at Canadian Tire in 2026"))
        assertEquals(SpendQuery(category = "restaurants", from = LocalDate.of(2026, 1, 1), to = today), r("on restaurants this year"))
        assertEquals(SpendQuery(category = "utilities"), r("for hydro"))
        assertEquals(SpendQuery(from = LocalDate.of(2026, 9, 1), to = LocalDate.of(2026, 9, 30)), r("last month"))
        assertEquals(SpendQuery(merchant = "my vacation".substringAfter(' ')), r("on my vacation"))
        // A sentence, not a question about spending.
        assertNull(FileSpending.parse(FilesRouter.fold("on the thing my brother told me about at work"), "on the thing my brother told me about at work", today))
    }

    // ------------------------------------------------------------------ dates and reminders

    @Test fun datesComeFromFieldsOnly() {
        // The text holds a due date, a return date and an expiry; the fields hold none: no date at all.
        val bare = file(FileKind.BILL, mapOf("merchant" to "Hydro-Québec", "total" to "142.00"), text = "Due date: 2026-10-24\nReturn by 2026-10-25\nExpiry 2026-11-01")
        assertEquals(emptyList<FileDate>(), FileDates.of(bare))
        assertEquals(emptyList<FileDate>(), FileDates.upcoming(FileIndex(listOf(bare)), today))
        // Each date belongs to its kinds: a receipt's due field isn't a bill's due date; a receipt's expiry isn't an ID's.
        val odd = receipt("Esso", "2026-10-01", "40.00", "CAD", "due" to "2026-10-24", "expiry" to "2026-10-30")
        assertEquals(emptyList<FileDate>(), FileDates.of(odd))
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-24")
        val drill = receipt("Canadian Tire", "2026-10-10", "129.99", "CAD", "return_by" to "2026-11-09", "warranty" to "2027-10-10")
        val passport = file(FileKind.ID, mapOf("expiry" to "2027-01-10"), name = "Passport")
        val lease = file(FileKind.DOCUMENT, mapOf("date" to "2026-07-01", "expiry" to "2027-06-30"))
        val inbox = file(FileKind.BILL, mapOf("merchant" to "Bell", "due" to "2026-10-25"), state = FileState.INBOX)
        val past = bill("Vidéotron", "2026-09-01", "35.00", "2026-10-01")
        val idx = FileIndex(listOf(hydro, drill, passport, lease, inbox, past))
        val up = FileDates.upcoming(idx, today)
        // Each kind's own window: due 14 days, return 14 (the drill's return is 18 days off), warranty 30, expiry 90.
        assertEquals(listOf(hydro.id to DateKind.DUE, passport.id to DateKind.EXPIRY), up.map { it.entry.id to it.kind })
        assertEquals(listOf(drill.id to DateKind.RETURN), FileDates.upcoming(idx, today, setOf(DateKind.RETURN), to = LocalDate.of(2026, 11, 30)).map { it.entry.id to it.kind })
    }

    @Test fun remindersLiveInTheEntryAndAreSaidFromTheirDay() {
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-25")
        val idx = FileIndex(listOf(hydro))
        val d = FileDates.of(hydro).single()
        // Due in 3 days, Wednesday morning: "Add to my brief" puts it in tomorrow's brief (2 days ahead of its date).
        val now = ZonedDateTime.of(2026, 10, 22, 10, 0, 0, 0, zone)
        val next = FileDates.nextBrief(now)
        assertEquals(LocalDate.of(2026, 10, 23), next)
        assertEquals(LocalDate.of(2026, 10, 23), FileDates.remindOn(d, next))
        val set = FileRemind.set(idx, d, LocalDate.of(2026, 10, 23))!!
        assertEquals("due:2026-10-23", set.entries.single().fields[FileRemind.FIELD]!!.value)
        assertEquals(FieldBy.YOU, set.entries.single().fields[FileRemind.FIELD]!!.by)
        // Set once: a second tap changes nothing.
        assertNull(FileRemind.set(set, d, LocalDate.of(2026, 10, 24)))
        assertEquals(emptyList<FileDate>(), FileRemind.due(set, today))
        assertEquals(listOf(DateKind.DUE), FileRemind.due(set, LocalDate.of(2026, 10, 23)).map { it.kind })
        assertEquals(listOf(DateKind.DUE), FileRemind.due(set, LocalDate.of(2026, 10, 25)).map { it.kind })
        // After its date: gone from the brief.
        assertEquals(emptyList<FileDate>(), FileRemind.due(set, LocalDate.of(2026, 10, 26)))
        assertEquals(idx.entries.single().fields, FileRemind.remove(set, hydro.id, DateKind.DUE)!!.entries.single().fields)
        // A far date waits for its lead; a date already gone gets none.
        val passport = file(FileKind.ID, mapOf("expiry" to "2027-01-10"))
        assertEquals(LocalDate.of(2026, 12, 11), FileDates.remindOn(FileDates.of(passport).single(), next))
        assertNull(FileDates.remindOn(FileDate(hydro, DateKind.DUE, LocalDate.of(2026, 10, 20)), next))
    }

    // m20-1: a reminder's day follows its file's date. Dates a year from the real clock, as setField reads the next brief
    // from now (FilesScreen's editor calls setField(idx, id, key, value); a new parameter needs a default).
    private val later: LocalDate = LocalDate.now().plusYears(1)

    /** A bill due [due], its reminder set as filing stores it (FileDates.remindOn: 2 days ahead). */
    private fun remindedBill(due: LocalDate): Pair<FileEntry, FileIndex> {
        val e = bill("Hydro-Québec", due.minusMonths(1).toString(), "142.00", due.toString())
        return e to FileRemind.set(FileIndex(listOf(e)), FileDates.of(e).single(), due.minusDays(2), FieldBy.READ)!!
    }

    private fun briefIds(idx: FileIndex, day: LocalDate): List<FileId> = FileBrief.of(idx, day, zone).reminders.map { it.entry.id }

    @Test fun aBillsDateMovedEarlierIsInTheBriefFromItsNewLeadDay() {
        // m20-1: fails on the base: setField leaves "remind" on the old day, and FileRemind.due needs that day to have come
        // while the date hasn't passed, so a due date moved more than 2 days earlier is never said.
        val (e, idx) = remindedBill(later)
        val moved = later.minusDays(6)
        val set = FileViews.setField(idx, e.id, "due", moved.toString())!!
        for (day in listOf(moved.minusDays(2), moved.minusDays(1), moved)) assertEquals("brief of $day", listOf(e.id), briefIds(set, day))
        assertEquals(emptyList<FileId>(), briefIds(set, moved.minusDays(3)))
        // The file's page shows the new day ("In your brief on"), and "Add to my brief" finds it already there.
        assertEquals(mapOf(DateKind.DUE to moved.minusDays(2)), FileRemind.of(set.entry(e.id)!!))
        assertNull(FileRemind.set(set, FileDates.of(set.entry(e.id)!!).single(), moved.minusDays(2)))
        // Two days earlier (the brief's case): the base says it on the new date only, never two days ahead of it.
        val (e2, idx2) = remindedBill(later)
        val two = FileViews.setField(idx2, e2.id, "due", later.minusDays(2).toString())!!
        assertEquals(listOf(e2.id), briefIds(two, later.minusDays(4)))
        assertEquals(listOf(e2.id), briefIds(two, later.minusDays(3)))
    }

    @Test fun aBillsDateMovedLaterIsSaidFromItsNewLeadDayOnly() {
        // m20-1: fails on the base: the old day stays, so the brief says the bill every morning from it to the new date.
        val (e, idx) = remindedBill(later)
        val moved = later.plusDays(10)
        val set = FileViews.setField(idx, e.id, "due", moved.toString())!!
        for (day in listOf(later.minusDays(2), later, moved.minusDays(3))) assertEquals("brief of $day", emptyList<FileId>(), briefIds(set, day))
        assertEquals(listOf(e.id), briefIds(set, moved.minusDays(2)))
        assertEquals(mapOf(DateKind.DUE to moved.minusDays(2)), FileRemind.of(set.entry(e.id)!!))
        // A field that isn't a date leaves the day as it was (passes on the base too).
        val total = FileViews.setField(set, e.id, "total", "150.00")!!
        assertEquals(mapOf(DateKind.DUE to moved.minusDays(2)), FileRemind.of(total.entry(e.id)!!))
    }

    @Test fun aDateClearedOrMovedIntoThePastDropsItsReminder() {
        // m20-1: fails on the base: "remind" stays, so the page still says "In your brief on" a day, for no date or a past one.
        val (e, idx) = remindedBill(later)
        val cleared = FileViews.setField(idx, e.id, "due", "")!!
        assertNull(cleared.entry(e.id)!!.fields["due"])
        assertEquals(emptyMap<DateKind, LocalDate>(), FileRemind.of(cleared.entry(e.id)!!))
        val gone = LocalDate.now().minusDays(3)
        val past = FileViews.setField(idx, e.id, "due", gone.toString())!!
        assertEquals(emptyMap<DateKind, LocalDate>(), FileRemind.of(past.entry(e.id)!!))
        assertEquals(emptyList<FileId>(), briefIds(past, gone))
    }

    @Test fun aWarrantyOrExpiryMovedEarlierKeepsItsOwnLeadAndTheOtherReminder() {
        // m20-1: fails on the base: the same stale day for warranty and expiry (leads 7 and 30 days), never said.
        val r = later.minusDays(40)
        val drill = receipt("Canadian Tire", later.minusMonths(2).toString(), "129.99", "CAD", "return_by" to r.toString(), "warranty" to later.toString())
        var idx = FileIndex(listOf(drill))
        for (d in FileDates.of(drill)) idx = FileRemind.set(idx, d, d.date.minusDays(FileDates.LEAD.getValue(d.kind)), FieldBy.READ)!!
        val w = later.minusDays(15)
        val moved = FileViews.setField(idx, drill.id, "warranty", w.toString())!!
        assertEquals(mapOf(DateKind.RETURN to r.minusDays(2), DateKind.WARRANTY to w.minusDays(7)), FileRemind.of(moved.entry(drill.id)!!))
        assertEquals(listOf(DateKind.WARRANTY), FileBrief.of(moved, w.minusDays(7), zone).reminders.map { it.kind })
        val passport = file(FileKind.ID, mapOf("expiry" to later.toString()), name = "Passport")
        val p = FileRemind.set(FileIndex(listOf(passport)), FileDates.of(passport).single(), later.minusDays(30), FieldBy.READ)!!
        val renewed = later.minusDays(40)
        val set = FileViews.setField(p, passport.id, "expiry", renewed.toString())!!
        assertEquals(listOf(passport.id), briefIds(set, renewed.minusDays(30)))
        assertEquals(mapOf(DateKind.EXPIRY to renewed.minusDays(30)), FileRemind.of(set.entry(passport.id)!!))
    }

    @Test fun aReminderDayLaterThanItsDateIsSaidFromTheDatesLead() {
        // m20-1: fails on the base: a "remind" day after its date (stored before the fix, or restored) is never said, as
        // FileRemind.due needs the day to have come while the date hasn't passed. The finding's fix: minOf(day, date - lead).
        val hydro = file(FileKind.BILL, mapOf("merchant" to "Hydro-Québec", "date" to "2026-09-20", "total" to "142.00", "currency" to "CAD",
            "due" to "2026-10-25", FileRemind.FIELD to "due:2026-10-29"))
        val idx = FileIndex(listOf(hydro))
        for (d in 23..25) assertEquals("Oct $d", listOf(hydro.id), briefIds(idx, LocalDate.of(2026, 10, d)))
        assertEquals(emptyList<FileId>(), briefIds(idx, LocalDate.of(2026, 10, 22)))
        assertEquals(emptyList<FileId>(), briefIds(idx, LocalDate.of(2026, 10, 26)))
    }

    @Test fun addToMyBriefOnItsOwnSetsBriefRemindersOnly() {
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-30")
        val later = bill("Bell", "2026-10-01", "80.00", "2026-12-30")
        val idx = FileIndex(listOf(hydro, later))
        val now = ZonedDateTime.of(2026, 10, 22, 10, 0, 0, 0, zone)
        val out = FileRemind.autoAdd(idx, listOf(hydro.id, later.id), now)
        assertEquals("due:2026-10-28", out.entry(hydro.id)!!.fields[FileRemind.FIELD]!!.value)
        assertEquals(FieldBy.READ, out.entry(hydro.id)!!.fields[FileRemind.FIELD]!!.by)
        // l13-1: past its 14-day window, still reminded of 2 days ahead (fails on the base: autoAdd skips it, no field).
        assertEquals("due:2026-12-28", out.entry(later.id)!!.fields[FileRemind.FIELD]?.value)
        assertEquals(FieldBy.READ, out.entry(later.id)!!.fields[FileRemind.FIELD]?.by)
        // Nothing else of either file changed.
        assertEquals(idx.entry(hydro.id)!!.fields, out.entry(hydro.id)!!.fields - FileRemind.FIELD)
    }

    // l13-1: autoAdd (FileMoney.kt) skips every date past FileDates.AHEAD (14, 30, 90 days) and runs only when a file is
    // filed, so a bill due in 69 days, a year's warranty or a passport's expiry is never said in the brief. Fails on the
    // base: Bell, the TV, the passport and the lease get no reminder, the drill its return only.
    @Test fun addToMyBriefOnItsOwnRemindsOfDatesPastTheirWindow() {
        val now = ZonedDateTime.of(2026, 10, 22, 10, 0, 0, 0, zone)
        val bell = bill("Bell", "2026-10-01", "80.00", "2026-12-30")
        val drill = receipt("Canadian Tire", "2026-10-20", "129.99", "CAD", "return_by" to "2026-11-03", "warranty" to "2027-10-20")
        val tv = receipt("Best Buy", "2026-10-21", "899.99", "CAD", "return_by" to "2026-11-20")
        val passport = file(FileKind.ID, mapOf("expiry" to "2031-06-15"))
        val lease = file(FileKind.DOCUMENT, mapOf("warranty" to "2027-01-31", "expiry" to "2027-03-31"))
        val idx = FileIndex(listOf(bell, drill, tv, passport, lease))
        val out = FileRemind.autoAdd(idx, idx.entries.map { it.id }, now)
        // Each date its lead ahead: a bill and a return 2 days, a warranty 7, an expiry 30.
        assertEquals(mapOf(DateKind.DUE to LocalDate.of(2026, 12, 28)), FileRemind.of(out.entry(bell.id)!!))
        assertEquals(mapOf(DateKind.RETURN to LocalDate.of(2026, 11, 1), DateKind.WARRANTY to LocalDate.of(2027, 10, 13)), FileRemind.of(out.entry(drill.id)!!))
        assertEquals(mapOf(DateKind.RETURN to LocalDate.of(2026, 11, 18)), FileRemind.of(out.entry(tv.id)!!))
        assertEquals(mapOf(DateKind.EXPIRY to LocalDate.of(2031, 5, 16)), FileRemind.of(out.entry(passport.id)!!))
        assertEquals(mapOf(DateKind.WARRANTY to LocalDate.of(2027, 1, 24), DateKind.EXPIRY to LocalDate.of(2027, 3, 1)), FileRemind.of(out.entry(lease.id)!!))
        // All set by Robot on its own, never as you.
        for (e in idx.entries) assertEquals(FieldBy.READ, out.entry(e.id)!!.fields[FileRemind.FIELD]?.by)
        // What the brief says of Bell's bill: nothing on 27 Dec, then it from 28 Dec to its day, then nothing.
        fun bellOn(d: LocalDate) = FileRemind.due(out, d).filter { it.entry.id == bell.id }.map { it.kind }
        assertEquals(emptyList<DateKind>(), bellOn(LocalDate.of(2026, 12, 27)))
        assertEquals(listOf(DateKind.DUE), bellOn(LocalDate.of(2026, 12, 28)))
        assertEquals(listOf(DateKind.DUE), bellOn(LocalDate.of(2026, 12, 30)))
        assertEquals(emptyList<DateKind>(), bellOn(LocalDate.of(2026, 12, 31)))
    }

    // l13-1 guard (passes on the base; the fix must keep it): a date already gone gets no reminder, and one you set
    // yourself stays as you set it.
    @Test fun addToMyBriefOnItsOwnSkipsPastDatesAndKeepsYours() {
        val now = ZonedDateTime.of(2026, 10, 22, 10, 0, 0, 0, zone)
        val gone = bill("Rogers", "2026-09-20", "60.00", "2026-10-20")
        val bell = bill("Bell", "2026-10-01", "80.00", "2026-12-30")
        val mine = FileRemind.set(FileIndex(listOf(gone, bell)), FileDates.of(bell).single(), LocalDate.of(2026, 11, 1))!!
        val out = FileRemind.autoAdd(mine, listOf(gone.id, bell.id), now)
        assertNull(out.entry(gone.id)!!.fields[FileRemind.FIELD])
        assertEquals("due:2026-11-01", out.entry(bell.id)!!.fields[FileRemind.FIELD]!!.value)
        assertEquals(FieldBy.YOU, out.entry(bell.id)!!.fields[FileRemind.FIELD]!!.by)
    }

    @Test fun theBriefsLinesNameNoMerchantOnScreenAndNoPrivateFileAloud() {
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-24")
        val passport = file(FileKind.ID, mapOf("expiry" to "2026-11-15", "merchant" to "Passport Canada"))
        val drill = receipt("Canadian Tire", "2026-10-10", "129.99", "CAD", "return_by" to "2026-10-22")
        var idx = FileIndex(listOf(hydro, passport, drill, receipt("Costco", "2026-10-21", "84.12").let {
            it.copy(from = it.from.copy(filedBy = FiledBy.ROBOT, filedAt = LocalDate.of(2026, 10, 21).atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000))
        }))
        for (d in FileDates.upcoming(idx, today, to = today.plusYears(1))) idx = FileRemind.set(idx, d, today)!!
        val b = FileBrief.of(idx, today, zone)
        assertEquals(listOf(FileKind.RECEIPT), b.filed)
        val lines = FileMoneyText.brief(b, today)
        assertEquals(listOf("Robot filed 1 thing yesterday: 1 receipt.", "The return window for a purchase ends today.", "A bill is due Saturday October 24: \$142.00.",
            "An ID in Robot Files expires November 15, 2026."), lines.map { it.shown.render(en) })
        assertEquals(listOf("Robot filed 1 thing yesterday: 1 receipt.", "The return window for your Canadian Tire purchase ends today.",
            "Your Hydro-Québec bill is due Saturday October 24: \$142.00.", "An ID in Robot Files expires November 15, 2026."), lines.map { it.said.render(en) })
        assertEquals("Ta facture d’Hydro-Québec est due le samedi 24 octobre$nb: 142,00$nb\$.", lines[2].said.render(fr))
        assertFalse(lines.any { it.said.render(en).contains("Passport") })
    }

    @Test fun calendarWritesAlwaysTakeACardOnlyATapAnswers() {
        // Reminders from files go to add_event with FROM_CONTENT: a card even with new events set to run on their own and
        // Safety cards at "Only when Robot isn't sure who", and a spoken yes never answers it.
        val loosest = RobotSettings().let { s -> s.copy(approvals = s.approvals + (ToolName.ADD_EVENT to Approval.AUTO), safetyCards = SafetyCards.UNSURE_ONLY) }
        assertEquals(GateDecision.RUN, ApprovalGate.decide(ToolName.ADD_EVENT, false, loosest, asked = true))
        assertEquals(GateDecision.CONFIRM, ApprovalGate.decide(ToolName.ADD_EVENT, false, loosest, setOf(AskWhy.FROM_CONTENT), asked = true))
        assertEquals(AskWhy.FROM_CONTENT, CardAnswer.tapFor(setOf(AskWhy.FROM_CONTENT)))
        // With 1.1's alert ("alert": true, AskWhy.REMINDER, which a yes alone may answer) the file's reason still wins: a tap only.
        assertEquals(GateDecision.CONFIRM, ApprovalGate.decide(ToolName.ADD_EVENT, false, loosest, setOf(AskWhy.REMINDER, AskWhy.FROM_CONTENT), asked = true))
        assertEquals(AskWhy.FROM_CONTENT, CardAnswer.tapFor(setOf(AskWhy.REMINDER, AskWhy.FROM_CONTENT)))
        // Its title names a merchant only from a file that isn't private.
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-24")
        assertEquals("Pay Hydro-Québec bill", FileMoneyText.eventTitle(FileDates.of(hydro).single()).render(en))
        assertEquals("Payer la facture d’Hydro-Québec", FileMoneyText.eventTitle(FileDates.of(hydro).single()).render(fr))
        val id = file(FileKind.ID, mapOf("expiry" to "2027-01-10", "merchant" to "Passport Canada"))
        assertEquals("ID expires", FileMoneyText.eventTitle(FileDates.of(id).single()).render(en))
    }

    // ------------------------------------------------------------------ subscriptions

    @Test fun subscriptionsAreTheSameMerchantThreeMonthsInARow() {
        val vid = (7..10).map { m -> bill("Vidéotron", "2026-%02d-05".format(m), "35.00") }
        val netflix = (8..10).map { m -> bill("NETFLIX", "2026-%02d-12".format(m), "12.99") }
        val twice = (9..10).map { m -> bill("Bell", "2026-%02d-01".format(m), "80.00") }
        val gap = listOf(6, 8, 10).map { m -> bill("Rogers", "2026-%02d-01".format(m), "50.00") }
        val ended = (3..6).map { m -> bill("Fido", "2026-%02d-01".format(m), "40.00") }
        val receipts = (8..10).map { m -> receipt("Tim Hortons", "2026-%02d-03".format(m), "4.50") }
        val idx = FileIndex(vid + netflix + twice + gap + ended + receipts)
        val subs = FileSubscriptions.find(idx, today, zone = zone)
        assertEquals(listOf("Vidéotron" to 4, "NETFLIX" to 3), subs.map { it.merchant to it.months })
        assertEquals(YearMonth.of(2026, 10), subs.first().last)
        assertEquals(mapOf("CAD" to 4799L), FileSubscriptions.monthly(subs))
        val said = FileMoneyText.subscriptions(subs)
        assertEquals("2 subscriptions in your bills: \$47.99 a month.", said.text.render(en))
        assertEquals("2 subscriptions in your bills: \$47.99 a month. Your subscriptions: Vidéotron: \$35.00 a month and NETFLIX: \$12.99 a month.", said.spoken.render(en))
        assertEquals("2 abonnements dans tes factures$nb: 47,99$nb\$ par mois.", said.text.render(fr))
        assertEquals("Robot found no subscriptions in your bills: a merchant has to bill you 3 months in a row.", FileMoneyText.subscriptions(emptyList()).text.render(en))
    }

    @Test fun aSubscriptionStaysListedWhenItsLatestBillIsDueNextMonth() {
        // m20-3: fails on the base: a bill with no own date (05/11/2026 reads two ways) counts in its due month; find() takes
        // that future month as the latest and skips the whole merchant, earlier months and all (no subscriptions at all).
        val nov20 = LocalDate.of(2026, 11, 20)
        val bell = (8..10).map { m -> bill("Bell", "2026-%02d-05".format(m), "80.00", "2026-%02d-01".format(m + 1)) } +
            file(FileKind.BILL, mapOf("merchant" to "Bell", "total" to "80.00", "currency" to "CAD", "due" to "2026-12-01", "check" to "date"))
        val vid = (7..10).map { m -> bill("Vidéotron", "2026-%02d-05".format(m), "35.00") } +
            file(FileKind.BILL, mapOf("merchant" to "Vidéotron", "total" to "35.00", "currency" to "CAD", "due" to "2027-01-05", "check" to "date"))
        val subs = FileSubscriptions.find(FileIndex(bell + vid), nov20, zone = zone)
        assertEquals(listOf("Bell", "Vidéotron"), subs.map { it.merchant })
        assertTrue(subs.joinToString { "${it.merchant} ${it.months}" }, subs.all { it.months >= FileSubscriptions.MIN_MONTHS })
        assertEquals(mapOf("CAD" to 11500L), FileSubscriptions.monthly(subs))
        val said = FileMoneyText.subscriptions(subs)
        assertEquals("2 subscriptions in your bills: \$115.00 a month.", said.text.render(en))
        assertTrue(said.spoken.render(en), said.spoken.render(en).contains("Bell"))
        assertEquals("2 abonnements dans tes factures$nb: 115,00$nb\$ par mois.", said.text.render(fr))
        // A lone undated bill due next month is still no subscription (passes on the base too).
        assertEquals(emptyList<Subscription>(), FileSubscriptions.find(FileIndex(listOf(bell.last())), nov20, zone = zone))
    }

    // ------------------------------------------------------------------ clean-up

    @Test fun cleanupSuggestsAndNeverChangesAnything() {
        val first = receipt("Costco", "2026-08-14", "84.12")
        val copy = first.copy(id = FileId.of("%032x".format(++n))!!, from = first.from.copy(at = first.from.at + 5))
        val scan = file(FileKind.RECEIPT, mapOf("merchant" to "COSTCO", "date" to "2026-08-14", "total" to "84.12", "currency" to "CAD"), sha = "b".repeat(64))
        val namedScan = file(FileKind.RECEIPT, mapOf("merchant" to "Costco", "date" to "2026-08-14", "total" to "84.12", "currency" to "CAD"), sha = "c".repeat(64),
            named = true, name = "Costco, my copy")
        val ticket = file(FileKind.TICKET, mapOf("date" to "2026-09-01"))
        val futureTicket = file(FileKind.TICKET, mapOf("date" to "2026-12-01"))
        val returned = receipt("Canadian Tire", "2026-08-01", "129.99", "CAD", "return_by" to "2026-08-31")
        val warranty = receipt("Best Buy", "2026-08-01", "499.99", "CAD", "return_by" to "2026-08-31", "warranty" to "2027-08-01")
        val oldBill = bill("Bell", "2024-01-05", "80.00")
        val oldTax = file(FileKind.BILL, mapOf("merchant" to "Bell", "date" to "2023-01-05", "total" to "80.00"), tags = listOf(Drawers.TAX_TAG))
        val slip = file(FileKind.TAX_SLIP, mapOf("year" to "2019", "slip" to "T4"))
        val broken = file(FileKind.TICKET, mapOf("date" to "2026-01-01"), damaged = true)
        val inbox = file(FileKind.TICKET, mapOf("date" to "2026-01-01"), state = FileState.INBOX)
        val idx = FileIndex(listOf(first, copy, scan, namedScan, ticket, futureTicket, returned, warranty, oldBill, oldTax, slip, broken, inbox))
        val before = FileIndexCodec.encode(idx).toList()
        val s = FileCleanup.suggest(idx, today, zone = zone)
        assertEquals(listOf(copy.id to CleanupWhy.DUPLICATE, first.id to CleanupWhy.NEAR_DUPLICATE, scan.id to CleanupWhy.NEAR_DUPLICATE,
            ticket.id to CleanupWhy.PAST_TICKET, returned.id to CleanupWhy.RETURN_CLOSED, oldBill.id to CleanupWhy.OLD_BILL), s.map { it.entry.id to it.why })
        // The copy that stays is named: one you named; else the first in.
        assertEquals(first.id, s.first().of)
        assertEquals(namedScan.id, s[1].of)
        // Suggestions only: the index is byte for byte the same.
        assertEquals(before, FileIndexCodec.encode(idx).toList())
        // No delete anywhere in the clean-up's code: nothing in FileCleanup returns an index.
        assertTrue(FileCleanup::class.java.declaredMethods.none { it.returnType == FileIndex::class.java })
        // Tax files: kept six years from the end of their year.
        assertEquals(2025, FileCleanup.keepUntil(slip))
        assertEquals("Keep until the end of 2025: the CRA and Revenu Québec ask you to keep tax records for six years.", FileMoneyText.keepUntil(slip)!!.render(en))
        assertNull(FileCleanup.keepUntil(oldBill))
        assertEquals("Its return window closed on August 31, 2026, and no warranty is running.", FileMoneyText.why(s[4]).render(en))
    }

    // ------------------------------------------------------------------ the phrases

    @Test fun f10sPhrasesInBothLanguages() {
        fun r(s: String) = FilesRouter.route(s, today = today)
        val spend = r("how much did I spend on gas in August") as FilesCommand.Spend
        assertEquals(SpendQuery(category = "fuel", from = LocalDate.of(2026, 8, 1), to = LocalDate.of(2026, 8, 31)), spend.query)
        assertEquals(Lang.EN, spend.lang)
        val depense = r("combien j'ai dépensé en essence en août") as FilesCommand.Spend
        assertEquals(spend.query, depense.query)
        assertEquals(Lang.FR, depense.lang)
        assertEquals(SpendQuery(merchant = "Costco", from = LocalDate.of(2026, 10, 1), to = today), (r("How much have I spent at Costco this month?") as FilesCommand.Spend).query)
        assertEquals(SpendQuery(merchant = "Costco", from = LocalDate.of(2026, 10, 1), to = today), (r("combien ai-je dépensé chez Costco ce mois-ci") as FilesCommand.Spend).query)
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.DUE), Span.THIS_WEEK, "", Lang.EN), r("what bills are due this week"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.DUE), Span.THIS_WEEK, "", Lang.FR), r("quelles factures sont dues cette semaine"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.DUE), Span.SOON, "", Lang.EN), r("which bills are due soon"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.DUE), Span.THIS_MONTH, "", Lang.FR), r("quelles factures je dois payer ce mois-ci"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.DUE), Span.ANY, "hydro", Lang.EN), r("when is my Hydro bill due"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.EXPIRY), Span.SOON, "", Lang.EN), r("what documents are expiring soon"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.EXPIRY), Span.SOON, "", Lang.FR), r("quels documents expirent bientôt"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.EXPIRY), Span.ANY, "passport", Lang.EN), r("when does my passport expire"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.EXPIRY), Span.ANY, "passeport", Lang.FR), r("quand expire mon passeport"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.RETURN), Span.SOON, "", Lang.EN), r("what can I still return"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.RETURN), Span.SOON, "", Lang.FR), r("qu'est-ce que je peux encore retourner"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.WARRANTY), Span.SOON, "", Lang.EN), r("what's still under warranty"))
        assertEquals(FilesCommand.Upcoming(setOf(DateKind.WARRANTY), Span.SOON, "", Lang.FR), r("qu'est-ce qui est encore sous garantie"))
        assertEquals(FilesCommand.Subscriptions(Lang.EN), r("what subscriptions do I have"))
        assertEquals(FilesCommand.Subscriptions(Lang.FR), r("quels sont mes abonnements"))
        // Misfires: prices (the web's), the calendar, routines' reminders, a subscription to cancel, a fridge.
        for (t in listOf("how much does gas cost in Montreal", "how much is a passport renewal", "what's due on my calendar this week",
            "remind me to pay the hydro bill on Friday", "cancel my Netflix subscription", "when does the pharmacy close", "how much money do I have",
            "what's expiring in my fridge", "how much did the plumber charge", "my taxes are due soon", "how much do I pay for internet",
            "combien coûte l'essence à Montréal", "rappelle-moi de payer la facture d'Hydro vendredi", "annule mon abonnement Netflix",
            "qu'est-ce qui expire dans mon frigo", "when does my subscription expire")) assertNull(t, r(t))
    }

    @Test fun answersToWhatsComingUp() {
        val hydro = bill("Hydro-Québec", "2026-09-20", "142.00", "2026-10-24")
        val bell = bill("Bell", "2026-10-01", "80.00", "2026-10-26")
        val idx = FileIndex(listOf(hydro, bell))
        val found = FileDates.upcoming(idx, today, setOf(DateKind.DUE), FileMoneyText.until(Span.THIS_WEEK, today))
        assertEquals(listOf(hydro.id), found.map { it.entry.id })
        val said = FileMoneyText.upcoming(DateKind.DUE, Span.THIS_WEEK, found)
        assertEquals("1 bill is due this week. The soonest is October 24, 2026.", said.text.render(en))
        assertEquals("1 bill is due this week. Hydro-Québec. Due October 24, 2026: \$142.00.", said.spoken.render(en))
        assertEquals("1 facture est due cette semaine. La date la plus proche$nb: 24 octobre 2026.", said.text.render(fr))
        assertEquals("No bills are due today.", FileMoneyText.upcoming(DateKind.DUE, Span.TODAY, emptyList()).text.render(en))
        assertEquals("2 bills are due in the next 14 days. The soonest is October 24, 2026.",
            FileMoneyText.upcoming(DateKind.DUE, Span.SOON, FileDates.upcoming(idx, today, setOf(DateKind.DUE))).text.render(en))
    }

    // m20-2: "what's due [span]" from the span's own first day: the fix's public FileMoneyText.from(span, today), beside
    // until. Read by reflection so the class compiles on the base, where a span has no start and every span starts today.
    private val startFn = FileMoneyText::class.java.methods.firstOrNull { it.name == "from" && it.parameterTypes.toList() == listOf(Span::class.java, LocalDate::class.java) }
    private val how = if (startFn == null) "no FileMoneyText.from(Span, LocalDate): every span starts today, as on the base" else "start from FileMoneyText.from"
    private fun startOf(span: Span, day: LocalDate): LocalDate = startFn?.invoke(FileMoneyText, span, day) as LocalDate? ?: day

    /** What Robot finds for [words] said on [day]: the command they route to, and the dates from its span's start to its end (PanelFiles.upcoming). */
    private fun dueFor(idx: FileIndex, words: String, day: LocalDate): Pair<FilesCommand.Upcoming, List<FileDate>> {
        val c = FilesRouter.route(words, today = day) as? FilesCommand.Upcoming ?: throw AssertionError("not a what's-due question: $words")
        return c to FileDates.upcoming(idx, startOf(c.span, day), c.kinds, FileMoneyText.until(c.span, day))
    }

    private fun dueBill(merchant: String, due: LocalDate) = bill(merchant, due.minusMonths(1).toString(), "50.00", due.toString())
    private val wed = LocalDate.of(2026, 11, 18) // a Wednesday

    private fun asks(idx: FileIndex, day: LocalDate, span: Span, expect: List<LocalDate>, vararg said: Pair<String, Lang>) {
        for ((words, lang) in said) {
            val (c, found) = dueFor(idx, words, day)
            assertEquals(words, Triple(setOf(DateKind.DUE), span, lang), Triple(c.kinds, c.span, c.lang))
            assertEquals("$words ($how)", expect, found.map { it.date })
        }
    }

    @Test fun whatsDueTomorrowLeavesOutTodaysBills() {
        // m20-2: fails on the base: "tomorrow" counts from today, so today's bill is said as due tomorrow (2 bills, today first).
        val idx = FileIndex(listOf(dueBill("Hydro-Québec", wed), dueBill("Bell", wed.plusDays(1)), dueBill("Vidéotron", wed.plusDays(2))))
        asks(idx, wed, Span.TOMORROW, listOf(wed.plusDays(1)), "what bills are due tomorrow" to Lang.EN, "What bills are due tomorrow?" to Lang.EN,
            "quelles factures sont dues demain" to Lang.FR)
        val said = FileMoneyText.upcoming(DateKind.DUE, Span.TOMORROW, dueFor(idx, "what bills are due tomorrow", wed).second)
        assertEquals(how, "1 bill is due tomorrow. The soonest is November 19, 2026.", said.text.render(en))
        val f = said.text.render(fr)
        assertTrue(f, f.startsWith("1 facture") && f.contains("19 novembre 2026"))
        // New Year's Eve: tomorrow is next year's first day, not today's bill.
        val eve = LocalDate.of(2026, 12, 31)
        asks(FileIndex(listOf(dueBill("Bell", eve), dueBill("Hydro-Québec", eve.plusDays(1)))), eve, Span.TOMORROW, listOf(eve.plusDays(1)),
            "what bills are due tomorrow" to Lang.EN)
    }

    @Test fun whatsDueNextWeekStartsOnTheMondayAfter() {
        // m20-2: fails on the base: "next week" counts from today, so this Friday's bill is counted and named as the soonest.
        val idx = FileIndex(listOf(dueBill("Vidéotron", wed.plusDays(2)), dueBill("Bell", wed.plusDays(6)), dueBill("Hydro-Québec", wed.plusDays(12))))
        asks(idx, wed, Span.NEXT_WEEK, listOf(wed.plusDays(6)), "What bills are due next week?" to Lang.EN, "what bills are due next week" to Lang.EN,
            "quelles factures sont dues la semaine prochaine" to Lang.FR, "Quelles factures sont dues la semaine prochaine ?" to Lang.FR)
        val said = FileMoneyText.upcoming(DateKind.DUE, Span.NEXT_WEEK, dueFor(idx, "what bills are due next week", wed).second)
        assertEquals(how, "1 bill is due next week. The soonest is November 24, 2026.", said.text.render(en))
        val f = said.text.render(fr)
        assertTrue(f, f.startsWith("1 facture") && f.contains("24 novembre 2026") && !f.contains("20 novembre"))
        // On Sunday, next week starts tomorrow (today's bill isn't in it); on Monday, in seven days.
        val sun = LocalDate.of(2026, 11, 22)
        asks(FileIndex(listOf(dueBill("Bell", sun), dueBill("Hydro-Québec", sun.plusDays(1)), dueBill("Vidéotron", sun.plusDays(7)), dueBill("Fido", sun.plusDays(8)))),
            sun, Span.NEXT_WEEK, listOf(sun.plusDays(1), sun.plusDays(7)), "what bills are due next week" to Lang.EN)
        val mon = sun.plusDays(1)
        asks(FileIndex(listOf(dueBill("Bell", mon.plusDays(6)), dueBill("Hydro-Québec", mon.plusDays(7)))), mon, Span.NEXT_WEEK, listOf(mon.plusDays(7)),
            "quelles factures sont dues la semaine prochaine" to Lang.FR)
    }

    @Test fun whatsDueNextMonthStartsOnTheFirst() {
        // m20-2: fails on the base: "next month" counts from today, so the rest of this month is counted too (4 bills, not 2).
        val idx = FileIndex(listOf(dueBill("Vidéotron", wed.plusDays(2)), dueBill("Bell", LocalDate.of(2026, 11, 30)), dueBill("Hydro-Québec", LocalDate.of(2026, 12, 1)),
            dueBill("Fido", LocalDate.of(2026, 12, 31)), dueBill("Rogers", LocalDate.of(2027, 1, 1))))
        asks(idx, wed, Span.NEXT_MONTH, listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)), "what bills are due next month" to Lang.EN,
            "quelles factures sont dues le mois prochain" to Lang.FR)
        val said = FileMoneyText.upcoming(DateKind.DUE, Span.NEXT_MONTH, dueFor(idx, "what bills are due next month", wed).second)
        val t = said.text.render(en)
        assertTrue(t, t.startsWith("2 bills are due") && t.endsWith("The soonest is December 1, 2026."))
        val f = said.text.render(fr)
        assertTrue(f, f.startsWith("2 factures") && f.contains("décembre 2026") && !f.contains("novembre"))
        // Mid-December: next month is January of next year.
        asks(idx, LocalDate.of(2026, 12, 15), Span.NEXT_MONTH, listOf(LocalDate.of(2027, 1, 1)), "what bills are due next month" to Lang.EN)
    }

    @Test fun eachSpanStartsOnItsOwnFirstDayAndTheOthersToday() {
        // m20-2: fails on the base: no span has a start day (only FileMoneyText.until), so tomorrow, next week and next month start today.
        val expect = mapOf(Span.SOON to wed, Span.TODAY to wed, Span.TOMORROW to wed.plusDays(1), Span.THIS_WEEK to wed, Span.NEXT_WEEK to LocalDate.of(2026, 11, 23),
            Span.THIS_MONTH to wed, Span.NEXT_MONTH to LocalDate.of(2026, 12, 1), Span.ANY to wed)
        assertEquals(how, expect, Span.entries.associateWith { startOf(it, wed) })
        // Today and this week still count today's bill (passes on the base too).
        val idx = FileIndex(listOf(dueBill("Hydro-Québec", wed), dueBill("Vidéotron", wed.plusDays(2)), dueBill("Bell", wed.plusDays(6))))
        asks(idx, wed, Span.TODAY, listOf(wed), "what bills are due today" to Lang.EN)
        asks(idx, wed, Span.THIS_WEEK, listOf(wed, wed.plusDays(2)), "j'ai-tu des factures à payer cette semaine" to Lang.FR)
    }

    @Test fun moneyAndDatesCrossProcesses() {
        val p = app.heyrobot.core.i18n.FilesStrings.dateAmount("date" to app.heyrobot.core.i18n.FilesStrings.dateDue("date" to Arg.Date(LocalDate.of(2026, 10, 17))),
            "amount" to Arg.Money(14200, "CAD"))
        val back = PhraseWire.decode(PhraseWire.encode(p))
        assertNotNull(back)
        assertEquals(p.render(fr), back!!.render(fr))
        val m = app.heyrobot.core.i18n.FilesStrings.inMonth("month" to Arg.Month(2026, 9))
        assertEquals("en septembre 2026", PhraseWire.decode(PhraseWire.encode(m))!!.render(fr))
    }

    /**
     * FX2 (F13's note): a file as Robot says it aloud, never its name read raw ("2026-08-14 Costco 84.12 CAD", "IMG_2034.jpg");
     * a private file by its kind; the name you gave it as you gave it. « de » elided before a vowel or a mute h only.
     */
    @Test fun aFileAsRobotSaysIt() {
        val costco = receipt("Costco", "2026-08-14", "84.12").copy(name = "2026-08-14 Costco 84.12 CAD")
        assertEquals("a receipt from Costco on August 14, 2026", FileMoneyText.said(costco).render(en))
        assertEquals("un reçu de Costco du 14 août 2026", FileMoneyText.said(costco).render(fr))
        assertEquals("un reçu d’Esso du 1er août 2026", FileMoneyText.said(receipt("Esso", "2026-08-01", "61.40")).render(fr))
        val depot = file(FileKind.BILL, mapOf("merchant" to "Home Depot"), name = "2026-09 Home Depot 42.00 CAD")
        assertEquals("a bill from Home Depot", FileMoneyText.said(depot).render(en))
        assertEquals("une facture de Home Depot", FileMoneyText.said(depot).render(fr))
        assertEquals("une facture d’Hydro-Québec", FileMoneyText.said(file(FileKind.BILL, mapOf("merchant" to "Hydro-Québec"))).render(fr))
        val photo = file(FileKind.PHOTO, emptyMap(), name = "IMG_2034.jpg")
        assertEquals("a photo", FileMoneyText.said(photo).render(en))
        assertEquals(null, FileMoneyText.more(photo))
        assertEquals("a receipt from August 14, 2026", FileMoneyText.said(file(FileKind.RECEIPT, mapOf("date" to "2026-08-14"))).render(en))
        val yours = file(FileKind.DOCUMENT, emptyMap(), name = "Lease for the cottage", named = true)
        assertEquals("Lease for the cottage", FileMoneyText.said(yours).render(en))
        val medical = file(FileKind.MEDICAL, mapOf("merchant" to "Clinique Saint-Louis", "date" to "2026-08-14"), name = "Clinique Saint-Louis 2026-08-14", named = true)
        assertEquals(FilesStrings.kind(FileKind.MEDICAL).render(en), FileMoneyText.said(medical).render(en))
        assertEquals(null, FileMoneyText.more(medical))
        // who(): a merchant, else your name for it, else nothing (the caller says its kind), never Robot's or the sender's name.
        assertEquals(null, FileMoneyText.who(file(FileKind.BILL, mapOf("due" to "2026-10-25"), name = "2026-10 Bell 80.00 CAD due 2026-10-25")))
        assertEquals("Lease for the cottage", FileMoneyText.who(yours))
        // One elision rule for both: no « d' » before an aspirated h.
        for (m in listOf("Esso", "IKEA", "Hydro-Québec", "Hydro Ottawa", "Hôtel-Dieu", "Yves Rocher", "Uniprix")) assertTrue(m, FilesStrings.elides(m))
        for (m in listOf("Home Depot", "H&M", "Hyundai", "Honda", "Harvey's", "Costco", "Bell")) assertFalse(m, FilesStrings.elides(m))
        val rule = FilingRules.text(app.heyrobot.core.memory.MemoryFiling(kind = "RECEIPT", merchant = "Home Depot", drawer = "Maison"), Lang.FR)
        assertTrue(rule, rule.contains("de Home Depot"))
        val hydro = FilingRules.text(app.heyrobot.core.memory.MemoryFiling(kind = "BILL", merchant = "Hydro-Québec", drawer = "Maison"), Lang.FR)
        assertTrue(hydro, hydro.contains("d’Hydro-Québec") || hydro.contains("d'Hydro-Québec"))
    }

    /** FX2 (files-1.4-review.md R4): pounds said as « livres sterling », and amounts in several currencies added with « plus » aloud. */
    @Test fun poundsAndSeveralCurrenciesAloudInFrench() {
        val frVoice = fr.voice
        assertEquals("84 livres sterling et 12", app.heyrobot.core.i18n.Fmt.money(8412, "GBP", Lang.FR, app.heyrobot.core.i18n.Medium.VOICE))
        assertEquals("1 livre sterling", app.heyrobot.core.i18n.Fmt.money(100, "GBP", Lang.FR, app.heyrobot.core.i18n.Medium.VOICE))
        assertEquals("84,12${nb}GBP", app.heyrobot.core.i18n.Fmt.money(8412, "GBP", Lang.FR))
        val two = FileMoneyText.amounts(linkedMapOf("CAD" to 31240L, "USD" to 4550L))
        assertEquals("312 dollars et 40, plus 45 dollars américains et 50", two.render(frVoice))
        assertEquals("312,40${nb}\$ et 45,50${nb}USD", two.render(fr))
        assertEquals("\$312.40 and 45.50\u00A0USD", two.render(en))
        assertEquals("312 dollars et 40", FileMoneyText.amounts(linkedMapOf("CAD" to 31240L)).render(frVoice))
        // On the wire between processes (PhraseWire), the sum stays a sum.
        assertEquals(two.render(frVoice), PhraseWire.decode(PhraseWire.encode(two))!!.render(frVoice))
    }
}
