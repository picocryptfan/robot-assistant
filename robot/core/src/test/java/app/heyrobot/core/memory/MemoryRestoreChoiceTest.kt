// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * m25-2 (code-review-14, fix-cr-14-b): "who answers" choices in Memory come back from your own backup, Add or Replace,
 * as you made them; someone else's backup never sets one. Each backup goes through the backup's own codec
 * (MemoryCodec.toJson, then read), as BackupSources and RestoreReader do, and each check is what routes the next question
 * (MemoryChoices.find) and what goes into a question's prompt (MemoryEdits.forQuestions).
 */
class MemoryRestoreChoiceTest {
    private val t = 1_800_000_000_000L
    private val now = t + 86_400_000L
    private fun item(id: String, text: String, choice: MemoryChoice? = null, source: MemorySource = MemorySource.SAID, at: Long = t) =
        MemoryItem(id, text, source = source, createdAt = at, updatedAt = at, choice = choice)

    private val code = item("m_00mgk5x9cchoice1", "Ask your helper for code questions.", MemoryChoice("CODE", false, "claude"))
    private val math = item("m_00mgk5x9cchoice2", "Garde les questions de maths avec Robot.", MemoryChoice("MATH", true), MemorySource.TYPED)
    private val note = item("m_00mgk5x9cplain01", "My sister's birthday is in June.")

    private fun backup(vararg items: MemoryItem): List<MemoryItem> =
        (MemoryCodec.read(MemoryCodec.toJson(MemoryFile(items.toList()))) as MemoryParse.Ok).file.items

    private fun add(here: MemoryFile, items: List<MemoryItem>, mine: Boolean = true, at: Long = now) =
        MemoryRestore.add(here, items, emptyList(), mine = mine, now = at, people = { it }).file.items

    // m25-2: a new phone's Memory is empty, so the plan is FRESH and RestoreWriter adds. On the base entry() drops the
    // choice and the item comes back imported = YOURS: find gives null and the choices' words go into prompts as notes.
    @Test fun yourBackupOnANewPhone_keepsWhoAnswersEachKind() {
        val r = add(MemoryFile(), backup(code, math, note))
        assertEquals(3, r.size)
        assertEquals(MemoryChoice("CODE", false, "claude"), MemoryChoices.find(r, "CODE", now))
        assertEquals(MemoryChoice("MATH", true), MemoryChoices.find(r, "MATH", now))
        assertEquals(listOf(note.text), MemoryEdits.forQuestions(r, now).map { it.text })
    }

    // m25-2: Add onto a phone that has Memory already (the plan's ADD) takes the same path, with the same loss on the base.
    @Test fun addingYourBackupToAPhoneWithMemory_keepsTheChoice() {
        val here = MemoryFile(listOf(item("m_00mgk5x9chere001", "The car is in spot 14.", at = now - 1_000)))
        val r = add(here, backup(code, note))
        assertEquals(3, r.size)
        assertEquals(MemoryChoice("CODE", false, "claude"), MemoryChoices.find(r, "CODE", now))
        assertEquals(listOf("The car is in spot 14.", note.text), MemoryEdits.forQuestions(r, now).map { it.text })
    }

    // m25-2: a second move (restore, back up again, restore on the next phone) keeps the choice; on the base it's gone
    // after the first move already.
    @Test fun twoMovesInARow_keepTheChoice() {
        val first = add(MemoryFile(), backup(code))
        val second = add(MemoryFile(), backup(*first.toTypedArray()), at = now + 1)
        assertEquals(MemoryChoice("CODE", false, "claude"), MemoryChoices.find(second, "CODE", now + 1))
    }

    // m25-2 guard (passes on the base): Replace with your own backup keeps each choice already (MemoryRestore.kt:76).
    @Test fun replaceWithYourBackup_keepsEachChoice() {
        val r = MemoryRestore.replace(MemoryFile(), backup(code, math, note), emptyList(), mine = true, people = { it }).file.items
        assertEquals(MemoryChoice("CODE", false, "claude"), MemoryChoices.find(r, "CODE", now))
        assertEquals(MemoryChoice("MATH", true), MemoryChoices.find(r, "MATH", now))
    }

    // m25-2 guard (passes on the base): someone else's backup, Add or Replace, never sets who answers (it is content).
    @Test fun someoneElsesBackup_neverSetsARoute() {
        val added = add(MemoryFile(), backup(code, math), mine = false)
        val replaced = MemoryRestore.replace(MemoryFile(), backup(code, math), emptyList(), mine = false, people = { it }).file.items
        for (r in listOf(added, replaced)) {
            assertNull(MemoryChoices.find(r, "CODE", now))
            assertNull(MemoryChoices.find(r, "MATH", now))
        }
    }

    // Round c (check-fix-cr-14-b break 1): this phone's own choice and the backup's for the same kind in other words
    // (Import skips only the same words), after an Add of your own backup. A restore keeps one choice per kind, the newest
    // by its own time (updatedAt, the time MemoryChoices.find goes by), as MemoryChoices.put does.
    private val mine = item("m_00mgk5x9cmine001", "Keep code questions with Robot.", MemoryChoice("CODE", true), at = now - 1_000)
    private val car = item("m_00mgk5x9ccar0001", "The car is in spot 14.", at = now - 2_000)
    private fun holding(r: List<MemoryItem>, kind: String) = r.filter { it.choice?.kind == kind }.map { it.text }
    // Settings › Memory's delete (MemorySettings.kt, MemoryEdits.forget by id).
    private fun delete(r: List<MemoryItem>, text: String) =
        MemoryEdits.forget(MemoryFile(r), r.filter { it.text == text }.map { it.id }).first.items

    // Break 1, EN: you chose to keep code questions with Robot after the backup was made. On the base the backup's older
    // "Ask your helper" joins as a second choice for code questions, so the file holds two; only yours is kept. Its words
    // never become a note in prompts either.
    @Test fun addingAnOlderChoiceForAKindYouChose_keepsOnlyYourNewerOne() {
        val r = add(MemoryFile(listOf(mine, car)), backup(code, note))
        assertEquals(MemoryChoice("CODE", true), MemoryChoices.find(r, "CODE", now))
        assertEquals(listOf(mine.text), holding(r, "CODE"))
        assertEquals(listOf(car.text, note.text), MemoryEdits.forQuestions(r, now).map { it.text })
    }

    // Break 1, EN: delete "Keep code questions with Robot" and no choice for code questions is left. On the base the
    // backup's older one routes the next code question to the helper at once.
    @Test fun deletingYourChoiceAfterTheRestore_leavesNoneRouting() {
        val gone = delete(add(MemoryFile(listOf(mine, car)), backup(code, note)), mine.text)
        assertNull(MemoryChoices.find(gone, "CODE", now))
        assertEquals(emptyList<String>(), holding(gone, "CODE"))
    }

    // Break 1, FR, the other way round: the backup's choice for math questions was made before this phone's but changed
    // after it in Settings (both phones in use), so by its own time it is the newest, the one Robot follows, and the only
    // one kept; a restore never changes which choice routes. On the base both stay, and deleting the backup's hands math
    // questions back to this phone's older "Garde les questions de maths avec Robot".
    @Test fun aNewerChoiceFromTheBackup_isTheOnlyOneKept_fr() {
        val newer = item("m_00mgk5x9cmaths02", "Envoie les questions de maths à ton assistant.", MemoryChoice("MATH", false, "claude"),
            MemorySource.SETTINGS, at = now - 1_000).copy(createdAt = t - 1_000)
        val r = add(MemoryFile(listOf(math, car)), backup(newer, note))
        assertEquals(MemoryChoice("MATH", false, "claude"), MemoryChoices.find(r, "MATH", now))
        assertEquals(listOf(newer.text), holding(r, "MATH"))
        val gone = delete(r, newer.text)
        assertNull(MemoryChoices.find(gone, "MATH", now))
        assertEquals(listOf(car.text, note.text), MemoryEdits.forQuestions(gone, now).map { it.text })
    }

    // Guard (passes on the base, m25-2): a kind you never chose on this phone comes back from the backup and routes, next
    // to your own choice for another kind.
    @Test fun aKindYouNeverChose_keepsTheBackupsChoice() {
        val r = add(MemoryFile(listOf(mine, car)), backup(math, note))
        assertEquals(MemoryChoice("CODE", true), MemoryChoices.find(r, "CODE", now))
        assertEquals(MemoryChoice("MATH", true), MemoryChoices.find(r, "MATH", now))
        assertEquals(listOf(math.text), holding(r, "MATH"))
    }

    // Guard (passes on the base): content is untouched. Notes from both sides all land, and someone else's backup (its
    // choices are content and never route, which put() leaves alone too) keeps every item next to your choice for the
    // same kind.
    @Test fun contentItems_areUntouched() {
        val yours = add(MemoryFile(listOf(mine, car)), backup(code, note))
        assertEquals(listOf(car.text, note.text), yours.filter { it.choice == null }.map { it.text })
        val theirs = add(MemoryFile(listOf(mine, car)), backup(code, math, note), mine = false)
        assertEquals(listOf(mine.text, car.text, code.text, math.text, note.text), theirs.map { it.text })
        assertEquals(MemoryChoice("CODE", true), MemoryChoices.find(theirs, "CODE", now))
        assertNull(MemoryChoices.find(theirs, "MATH", now))
    }

    // Guard (passes on the base): Replace still takes your backup's items with their ids, its choices included, in place
    // of this phone's own choice (MemoryRestore.replace).
    @Test fun replaceOntoAPhoneWithItsOwnChoice_isUnchanged() {
        val items = backup(code, math, note)
        val r = MemoryRestore.replace(MemoryFile(listOf(mine, car)), items, emptyList(), mine = true, people = { it }).file.items
        assertEquals(items.map { it.id to it.text }, r.map { it.id to it.text })
        assertEquals(MemoryChoice("CODE", false, "claude"), MemoryChoices.find(r, "CODE", now))
        assertEquals(MemoryChoice("MATH", true), MemoryChoices.find(r, "MATH", now))
    }
}
