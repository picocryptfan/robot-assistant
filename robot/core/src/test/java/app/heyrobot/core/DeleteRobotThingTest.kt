// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// fix-143-lows (phone-142-rc4-b): typing "delete Robot test", a calendar event's name, gave a "Clear Robot's cache" card:
// the delete word put the phone's tools in front of the model, which called free_storage{what:robot}.
class DeleteRobotThingTest {
    private fun phone(q: String) = ToolGroup.PHONE in ToolRouter.route(q)

    @Test fun aThingNamedRobotIsntTheCache() {
        for (q in listOf("delete Robot test", "Delete Robot notes", "delete my Robot test", "supprime Robot test", "efface Robot test",
            // fix-143-lows-b: other determiners and verb forms.
            "delete this Robot test", "delete that Robot test", "delete all Robot test", "delete all the Robot tests", "deleting Robot test",
            "deleted Robot test", "supprime cette note Robot", "supprime ce Robot test", "supprimez la note Robot", "efface ta note Robot",
            // fix-143-lows-c: « l' », « tout » and three determiners; a count before Robot.
            "supprime l'événement Robot test", "supprime toutes les notes Robot", "delete all of the Robot notes", "delete these two Robot notes")) {
            assertFalse(q, phone(q))
            assertFalse(q, ToolName.FREE_STORAGE in ToolRouter.asked(q))
        }
        assertTrue(ToolGroup.NOTES in ToolRouter.route("delete Robot notes"))
    }

    @Test fun robotsCacheStillClears() {
        for (q in listOf("clear Robot's cache", "delete Robot's cache", "delete the Robot cache", "delete Robot data", "delete Robot",
            "vide le cache de Robot", "supprime le cache de Robot", "supprime les données de Robot", "delete Robot test from storage",
            // fix-143-lows-b: the wider determiners still leave Robot's own things to the phone's tools.
            "delete this Robot cache", "delete all Robot data", "deleting Robot's cache", "supprime cette cache de Robot", "efface tout le cache de Robot",
            // fix-143-lows-c: a storage ask with Robot at the end, and Robot's own downloads and models.
            "delete screenshots Robot", "delete downloads Robot", "supprime les téléchargements Robot", "delete everything Robot downloaded",
            "delete unused Robot models", "delete Robot please", "delete Robot from my phone", "delete Robot's downloads", "delete Robot's models")) {
            assertTrue(q, phone(q))
        }
        assertTrue(ToolName.FREE_STORAGE in ToolRouter.asked("clear Robot's cache"))
        assertTrue(ToolName.FREE_STORAGE in ToolRouter.asked("vide le cache de Robot"))
    }

    // fix-143-lows-d: PHONE goes only when the thing deleted is a note, list or event of Robot's, with only counts and
    // determiners before it; Robot itself, its model or voices, and a list running on past "and" or "of" keep it.
    @Test fun onlyRobotsNotesListsAndEventsDropThePhone() {
        val keep = listOf("supprime Robot de mon téléphone", "supprime Robot stp", "supprime Robot s'il te plaît", "efface Robot complètement",
            "delete the Robot model", "delete Robot's model", "delete Robot voices", "delete my screenshots and Robot notes",
            "delete old videos and Robot notes", "delete screenshots of Robot tests")
        val drop = listOf("supprime les deux notes Robot", "delete a Robot note", "supprime des notes Robot", "delete both Robot lists")
        val wrong = keep.filterNot { phone(it) } + drop.filter { phone(it) }
        assertTrue(wrong.toString(), wrong.isEmpty())
    }

    // fix-143-lows-e (review-fix-143-lows-d's three Lows): a word between Robot and the thing, or before it, and the French
    // possessive drop PHONE; a stored thing after "Robot test", or a second thing after "and" or « et », keeps it.
    @Test fun robotsOwnThingsDropThePhoneAndStoredThingsKeepIt() {
        val drop = listOf("delete the Robot shopping list", "delete Robot's shopping list", "delete Robot's last note",
            "delete the last Robot note", "delete the Robot calendar event", "delete my shopping list, Robot",
            "supprime la note de Robot", "supprime les notes de Robot", "supprime l'événement de Robot", "supprime la dernière note Robot",
            "supprime ma liste d'épicerie Robot", "efface la dernière note de Robot", "supprime le rappel de Robot",
            "supprime la liste d'épicerie de Robot", "supprime le dernier événement Robot")
        val keep = listOf("delete the Robot test videos", "delete Robot test downloads", "delete Robot test voices",
            "delete the Robot test model", "delete Robot test screenshots", "delete Robot notes and photos",
            "delete the Robot list and my downloads", "supprime les notes Robot et les photos", "supprime les vidéos Robot test",
            "supprime les téléchargements de Robot test", "efface les captures d'écran Robot test", "supprime le modèle Robot test",
            "supprime les voix Robot test", "supprime la liste Robot et mes téléchargements")
        val wrong = keep.filterNot { phone(it) } + drop.filter { phone(it) }
        assertTrue(wrong.toString(), wrong.isEmpty())
        for (q in drop) assertFalse(q, ToolName.FREE_STORAGE in ToolRouter.asked(q))
    }

    // fix-lows-143 (review-fix-143-lows-e's 4 Lows)
    @Test fun storedNamesAndEverythingFollowTheRule() {
        val keep = listOf("delete the Robot test pics", "delete the Robot test vids", "delete the Robot test clips", "delete the Robot test recordings",
            "delete the Robot test screen recordings", "delete the Robot test screen shots", "delete the Robot test apk", "delete the movies from the Robot test",
            "delete the selfies from the Robot test", "supprime les clips Robot test", "supprime les films du test Robot", "supprime les enregistrements d'écran Robot test",
            "delete Robot's audio notes", "supprime la note vocale de Robot", "supprime les notes vocales Robot", "delete my Robot voice note",
            "delete the Robot note or the list", "supprime la note ou la liste Robot", "delete Robot test, everything", "supprime les notes Robot, tout",
            "delete everything so Robot has room for notes", "delete the Robot test pictures", "delete the Robot test images", "delete the Robot test music",
            "Robot, delete my shopping list")
        for (q in keep) assertTrue("keep: $q", phone(q))
        val drop = listOf("delete everything on Robot's shopping list", "delete everything from the Robot list", "supprime tout de la liste Robot",
            "efface tout ce que Robot a noté")
        for (q in drop) assertFalse("drop: $q", phone(q))
    }

    // fix-lows-143-b (review-fix-lows-143, 4 and 5): « tout de suite » is "now", not "everything"; "except" / « sauf » keeps the
    // storage card (it deletes nothing on its own), never the note delete of the thing you asked to keep.
    @Test fun nowAndExceptFollowTheRule() {
        for (q in listOf("supprime la note de Robot tout de suite", "efface la liste Robot tout de suite", "supprime les notes Robot tout de suite"))
            assertFalse("drop: $q", phone(q))
        for (q in listOf("delete everything in Robot except my notes", "delete everything in Robot but my notes", "supprime tout dans Robot sauf les notes",
            "supprime tout de Robot excepté les listes", "supprime tout de suite"))
            assertTrue("keep: $q", phone(q))
    }

    // fix-lows-143-c (review-fix-lows-143-b, 3): besides, apart from, other than, « hormis » keep the storage card as "except"
    // does; a bare "other" ("the other note") still goes to the note delete.
    @Test fun exceptSynonymsFollowTheRule() {
        for (q in listOf("delete everything in Robot besides my notes", "delete everything in Robot apart from my notes",
            "delete everything in Robot other than my notes", "supprime tout dans Robot hormis les notes", "efface tout de Robot hormis les listes"))
            assertTrue("keep: $q", phone(q))
        for (q in listOf("delete the other Robot note", "delete the other note in Robot", "delete the other Robot list", "supprime l'autre note de Robot"))
            assertFalse("drop: $q", phone(q))
    }
}
