// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Skills 1.2: "Add to home screen" (skills-design §4.6, C10). The shortcut's secret is checked, its tap shows the card
// and never runs the steps (even at Just do it), a deleted or renamed skill or a wrong secret opens only a line, and a
// locked phone refuses as a skill said by name does.
class SkillShortcutTest {
    private val pasta = SkillFixtures.pasta().copy(level = SkillLevel.JUST_DO_IT)
    private val state = SkillShortcut.withSecret(SkillState(), pasta.id)
    private val secret = state.shortcuts.getValue(pasta.id)

    @Test fun aSecretIs128RandomBits() {
        assertTrue(SkillShortcut.validSecret(secret))
        assertEquals(SkillShortcut.SECRET_LENGTH, secret.length)
        assertNotEquals(secret, SkillShortcut.newSecret())
        assertFalse(SkillShortcut.validSecret("ABC"))
        assertFalse(SkillShortcut.validSecret(null))
    }

    @Test fun addingAgainKeepsTheSecret() {
        assertEquals(secret, SkillShortcut.withSecret(state, pasta.id).shortcuts[pasta.id])
    }

    @Test fun theSecretIsKeptInSkillsStateOnly() {
        val back = SkillStateFile.decode(SkillStateFile.encode(state))
        assertEquals(secret, back.shortcuts[pasta.id])
        // A bad id or secret in the file is left out.
        val bad = SkillStateFile.decode("""{"v":1,"shortcuts":{"s-pasta1":"short","../x":"$secret"}}""")
        assertTrue(bad.shortcuts.isEmpty())
        // A deleted skill's secret goes with its run.
        val other = SkillStateFile.record(state, "s-other1", SkillRunRecord(1L, 1, 1), keep = setOf("s-other1"))
        assertFalse(pasta.id in other.shortcuts)
    }

    @Test fun theRightSecretOpensTheCard() {
        assertEquals(SkillShortcut.Open.Card(pasta), SkillShortcut.open(listOf(pasta), state, pasta.id, pasta.name, secret))
    }

    @Test fun aWrongOrMissingSecretOpensOnlyALine() {
        for (k in listOf(null, "", SkillShortcut.newSecret(), secret.uppercase())) {
            val o = SkillShortcut.open(listOf(pasta), state, pasta.id, pasta.name, k)
            assertEquals(SkillRunCode.SHORTCUT_WRONG, (o as SkillShortcut.Open.Line).code)
        }
        // No secret kept (the state was lost or never had one): nothing opens.
        assertTrue(SkillShortcut.open(listOf(pasta), SkillState(), pasta.id, pasta.name, secret) is SkillShortcut.Open.Line)
    }

    @Test fun aDeletedOrRenamedSkillOpensOnlyALine() {
        val gone = SkillShortcut.open(emptyList(), state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line
        assertEquals(SkillRunCode.SHORTCUT_GONE, gone.code)
        val renamed = SkillShortcut.open(listOf(pasta.copy(name = "Supper")), state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line
        assertEquals(SkillRunCode.SHORTCUT_RENAMED, renamed.code)
        assertTrue(renamed.why.render(Langs.EN).contains("Supper"))
    }

    @Test fun theCardIsShownAndNeverRunEvenAtJustDoIt() {
        assertEquals(SkillGo.Run, SkillPolicy.decide(pasta, locked = false, phoneLock = false, messages = false))
        assertEquals(SkillGo.Card(tapOnly = false), SkillPolicy.shortcut(SkillPolicy.decide(pasta, locked = false, phoneLock = false, messages = false), messages = false))
        val ask = pasta.copy(level = SkillLevel.ASK_FIRST)
        assertTrue(SkillPolicy.shortcut(SkillPolicy.decide(ask, locked = false, phoneLock = false, messages = false), messages = false) is SkillGo.Card)
    }

    // Review L9: as the guide says, a message someone sent in the conversation makes the shortcut's card take only a tap.
    @Test fun aMessageInTheConversationMakesTheShortcutsCardTapOnly() {
        assertEquals(SkillGo.Card(tapOnly = true), SkillPolicy.shortcut(SkillPolicy.decide(pasta, locked = false, phoneLock = false, messages = true), messages = true))
        val ask = pasta.copy(level = SkillLevel.ASK_FIRST)
        assertEquals(SkillGo.Card(tapOnly = true), SkillPolicy.shortcut(SkillPolicy.decide(ask, locked = false, phoneLock = false, messages = true), messages = true))
        assertEquals(SkillGo.Card(tapOnly = false), SkillPolicy.shortcut(SkillPolicy.decide(ask, locked = false, phoneLock = false, messages = false), messages = false))
    }

    @Test fun aLockedPhoneOrAnOffSkillRunsNothing() {
        for (phoneLock in listOf(false, true))
            assertTrue(SkillPolicy.shortcut(SkillPolicy.decide(pasta, locked = true, phoneLock = phoneLock, messages = false), messages = false) is SkillGo.Refused)
        val off = pasta.copy(level = SkillLevel.OFF)
        assertTrue(SkillPolicy.shortcut(SkillPolicy.decide(off, locked = false, phoneLock = false, messages = false), messages = false) is SkillGo.Refused)
    }

    @Test fun theLinesAreInEnglishAndFrench() {
        val lines = listOf(SkillShortcut.gone(), SkillShortcut.unreadable().why, SkillShortcut.expired().why,
            (SkillShortcut.open(listOf(pasta), state, pasta.id, pasta.name, null) as SkillShortcut.Open.Line).why,
            (SkillShortcut.open(listOf(pasta.copy(name = "Supper")), state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line).why)
        val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
        for (p in lines) {
            assertNotEquals(p.render(Langs.EN), p.render(fr))
            assertTrue(p.render(fr).contains("raccourci") || p.render(fr).contains("accueil"))
        }
    }

    @Test fun aSkillsFileRobotCantReadIsNotADeletedSkill() {
        for (f in listOf(SkillFile.Damaged, SkillFile.TooNew(99)))
            assertEquals(SkillRunCode.SHORTCUT_UNREADABLE, (SkillShortcut.open(f, state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line).code)
        assertEquals(SkillShortcut.Open.Card(pasta), SkillShortcut.open(SkillFile.Ok(listOf(pasta)), state, pasta.id, pasta.name, secret))
        assertEquals(SkillRunCode.SHORTCUT_GONE, (SkillShortcut.open(SkillFile.Ok(emptyList()), state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line).code)
        assertEquals(SkillRunCode.SHORTCUT_EXPIRED, SkillShortcut.expired().code)
        // Review L10: a skill entry left out as unreadable may be the shortcut's: its own line, not "deleted".
        val skipped = SkillShortcut.open(SkillFile.Ok(emptyList(), dropped = 1), state, pasta.id, pasta.name, secret) as SkillShortcut.Open.Line
        assertEquals(SkillRunCode.SHORTCUT_SKIPPED, skipped.code)
        assertNotEquals(SkillShortcut.gone().render(Langs.EN), skipped.why.render(Langs.EN))
        assertNotEquals(skipped.why.render(Langs.EN), skipped.why.render(Langs(Lang.FR, Lang.FR, Lang.FR)))
        assertTrue(skipped.why.render(Langs(Lang.FR, Lang.FR, Lang.FR)).contains("raccourci"))
        // One that was read still opens, whatever else was left out.
        assertEquals(SkillShortcut.Open.Card(pasta), SkillShortcut.open(SkillFile.Ok(listOf(pasta), dropped = 1), state, pasta.id, pasta.name, secret))
        assertNotEquals(SkillShortcut.gone().render(Langs.EN), SkillShortcut.unreadable().why.render(Langs.EN))
        assertNotEquals(SkillShortcut.gone().render(Langs.EN), SkillShortcut.expired().why.render(Langs.EN))
    }

    @Test fun aDeletedSkillsSecretGoesWithIt() {
        val dir = java.nio.file.Files.createTempDirectory("skill-shortcut").toFile()
        try {
            val store = SkillStore(dir)
            assertTrue(store.save(pasta))
            val kept = store.editState { SkillShortcut.withSecret(it, pasta.id) }!!.shortcuts.getValue(pasta.id)
            assertTrue(store.delete(pasta.id))
            assertFalse(pasta.id in store.state().shortcuts)
            // Added back with the same id: the old shortcut opens only a line, and adding it again makes a new secret.
            assertTrue(store.save(pasta))
            assertEquals(SkillRunCode.SHORTCUT_WRONG, (SkillShortcut.open(store.skills(), store.state(), pasta.id, pasta.name, kept) as SkillShortcut.Open.Line).code)
            assertNotEquals(kept, store.editState { SkillShortcut.withSecret(it, pasta.id) }!!.shortcuts[pasta.id])
        } finally {
            dir.deleteRecursively()
        }
    }
}
