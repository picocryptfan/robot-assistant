// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.Action
import app.heyrobot.core.everyday.MapsApp
import app.heyrobot.core.output.HandsFreeCommand
import app.heyrobot.core.output.HandsFreeRouter
import app.heyrobot.core.output.PlaceWord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D19-2 (check-polish-car-8): C-8.3 starts Google Maps' route to its first match for the place you said in car mode, but it
 * did so in ToolExecutor.maps (:379) for every Action.MapsNavigate, so "navigate to Costco" typed at the panel and the
 * model's navigate tool started navigation too, under a card that says a search opened (ToolStrings mapsOpenedRoute).
 * The route goes only with the car's own ask: Action.MapsNavigate.drive (true only from PanelHandsFree.navigate), and
 * MapsChoice.search's route defaults to false (low 3). The card's line for a search stays the search's.
 */
class CarNavigateSearchOnlyTest {
    private val google = MapsApp(MapsChoice.GOOGLE_MAPS, "a".repeat(64), "Google Maps")
    private fun links(p: MapsPlan) = (p as MapsPlan.Open).links
    private fun drive(a: Action.MapsNavigate): Any? = a.javaClass.methods.firstOrNull { it.name == "getDrive" }?.invoke(a)

    // Fails at 391aa54cd: route defaults to true (CarMedia.kt:144), so a caller that names no drive gets google.navigation.
    @Test fun aSearchWithNoDriveOpensGoogleMapsSearchNotItsRoute() {
        for (q in listOf("Costco", "Tim%20Hortons")) {
            assertEquals("$q: Google Maps picked, no drive: its search, no navigation intent", listOf(MapsLink("geo:0,0?q=$q", MapsChoice.GOOGLE_MAPS)),
                links(MapsChoice.search(google, AppPin.OK, organic = false, q)))
        }
    }

    // Fails at 391aa54cd (no drive): "navigate to Costco" / « emmène-moi au Costco » typed, and the model's navigate tool,
    // give Action.MapsNavigate(destination) as ToolCalls parses it (Tools.kt:866): not a drive.
    @Test fun thePanelsAndTheModelsNavigateAreNotADrive() {
        for (place in listOf("Costco", "Tim Hortons")) {
            assertEquals("$place: the panel's and the model's navigate open a search", false, drive(Action.MapsNavigate(place)))
            assertEquals("$place, nearest: not a drive either", false, drive(Action.MapsNavigate(place, nearest = true)))
        }
    }

    // Neighbour (passes at 391aa54cd and must still): the car's spoken ask still routes.
    @Test fun theCarsSpokenAskStillRoutes() {
        assertEquals(listOf(MapsLink("google.navigation:q=Costco&mode=d", MapsChoice.GOOGLE_MAPS), MapsLink("geo:0,0?q=Costco", MapsChoice.GOOGLE_MAPS)),
            links(MapsChoice.search(google, AppPin.OK, organic = false, "Costco", route = true)))
    }
}
