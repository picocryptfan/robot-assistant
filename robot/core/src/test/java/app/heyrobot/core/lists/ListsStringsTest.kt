// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.lists

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ListsStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/** The default lists' names that Robot shows (core i18n ListsStrings) are the ones ListRole compares, in both languages (§2.2). */
class ListsStringsTest {
    @Test fun theRolesNamesAreTheCatalogs() {
        val fr = Langs.of(Lang.FR)
        assertEquals(listOf(ListsStrings.shopping().en(), ListsStrings.shopping().render(fr)), ListRole.SHOPPING.names)
        assertEquals(listOf(ListsStrings.todo().en(), ListsStrings.todo().render(fr)), ListRole.TODO.names)
    }

    // fix-lows-143-b (review-fix-lows-143): the reply for an item not on the list you named, in both languages.
    @Test fun notOnNamesTheListAndTheThings() {
        val p = ListsStrings.notOn("list" to "Groceries", "things" to "milk")
        assertEquals("Not on Groceries: milk.", p.en())
        assertEquals("Pas sur la liste Groceries\u00A0: milk.", p.render(Langs.of(Lang.FR)))
    }
}
