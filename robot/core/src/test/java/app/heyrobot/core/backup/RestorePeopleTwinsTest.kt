package app.heyrobot.core.backup

import app.heyrobot.core.AddressBook
import app.heyrobot.core.ContactMatcher
import app.heyrobot.core.ContactPhone
import app.heyrobot.core.Person
import app.heyrobot.core.PhoneKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-sec-14-b (security-14 vuln 2): a backup that isn't yours brings everyone unconfirmed, even when it holds the same
 * person twice (one number, one name, two ids). Merging the two used to confirm them, so a dictated text to that name
 * went to the file's number as surely as to someone you confirmed.
 */
class RestorePeopleTwinsTest {
    private val number = ContactPhone("+1 902 555 0142", PhoneKind.MOBILE, "Mobile")
    private val here = listOf(Person("here-zoe", "Zoé", emails = listOf("zoe@example.org")))
    private val file = listOf(Person("file-mom-1", "Mom", phones = listOf(number)), Person("file-mom-2", "Mom", phones = listOf(number)))

    private fun mom(people: List<Person>) = people.single { it.name == "Mom" }

    @Test fun twinsFromSomeoneElsesBackupStayUnconfirmed() {
        val add = RestoreMerge.people(here, file, RestoreMode.ADD, mine = false, now = 5)
        assertEquals(2, add.people.size)
        assertFalse(mom(add.people).confirmed)
        assertTrue(add.people.single { it.id == "here-zoe" }.confirmed)
        // "Text Mom": never the sure recipient, so People's card shows who before anything goes.
        val book = AddressBook(emptyList(), add.people)
        val matches = book.best("Mom")
        assertEquals(1, matches.size)
        assertFalse(ContactMatcher.sure(matches, 1))
        assertTrue(book.cards(matches) { emptyList() }.single().learned)
        // A second time: nothing added, nothing changed.
        val again = RestoreMerge.people(add.people, file, RestoreMode.ADD, mine = false, now = 6)
        assertEquals(0, again.added)
        assertEquals(0, again.updated)
        assertEquals(add.people, again.people)
    }

    @Test fun yourOwnBackupStillMergesThemAsBefore() {
        val add = RestoreMerge.people(here, file, RestoreMode.ADD, mine = true, now = 5)
        assertEquals(2, add.people.size)
        val m = mom(add.people)
        assertTrue(m.confirmed)
        assertEquals(1, m.phones.size)
        assertEquals(m.id, add.landed["file-mom-1"])
        assertEquals(m.id, add.landed["file-mom-2"])
        assertTrue(ContactMatcher.sure(AddressBook(emptyList(), add.people).best("Mom"), 1))
        val again = RestoreMerge.people(add.people, file, RestoreMode.ADD, mine = true, now = 6)
        assertEquals(0, again.added)
        assertEquals(add.people, again.people)
    }
}
