// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.everyday.MapsApp
import app.heyrobot.core.output.HandsFreeCommand
import app.heyrobot.core.output.HandsFreeRouter
import app.heyrobot.core.output.PlaceWord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * C-8.3 (polish-car-mode-findings.md, "A spoken destination other than home or work ends in a results list to tap"; the
 * user's yes, 21 Nov, STATUS item 162): "Navigate to Costco" / « Emmène-moi au Costco » in car mode, with Google Maps as
 * your maps app, starts the route to its first match by Google's documented navigation intent (google.navigation:q=…&mode=d),
 * with geo: kept second as the fallback. Organic Maps and any other app keep what they have: they document no
 * route-to-first-match. The words go through HandsFreeRouter as car mode hears them, then MapsChoice.search as
 * MapsApps.kt:91 calls it (the place Uri.encode'd, a space as %20). The spoken "Directions to Costco." /
 * « Itinéraire vers Costco. » (PanelHandsFree.navigate) is a phone row.
 */
class CarNavigateToPlaceTest {
    private val google = MapsApp(MapsChoice.GOOGLE_MAPS, "a".repeat(64), "Google Maps")
    private val osmand = MapsApp("net.osmand", "b".repeat(64), "OsmAnd")
    private fun links(p: MapsPlan) = (p as MapsPlan.Open).links

    /** The place car mode searches for [said], as the router gives it, encoded as MapsApps does (Uri.encode). */
    private fun place(said: String): String {
        val c = HandsFreeRouter.route(said, carMode = true)
        assertEquals("\"$said\" is a drive to a place", PlaceWord.OTHER, (c as? HandsFreeCommand.Navigate)?.place)
        return (c as HandsFreeCommand.Navigate).what.replace(" ", "%20")
    }

    private fun googleRoute(q: String) =
        listOf(MapsLink("google.navigation:q=$q&mode=d", MapsChoice.GOOGLE_MAPS), MapsLink("geo:0,0?q=$q", MapsChoice.GOOGLE_MAPS))

    // The user's words and two others. Fails on the head: search() gives Google Maps geo:0,0?q=Costco only (CarMedia.kt:146),
    // the results list you pick from by touch.
    @Test fun navigateToCostcoWithGoogleMapsStartsTheRoute() {
        for (said in listOf("Navigate to Costco", "take me to Costco", "directions to Costco", "drive me to Costco")) {
            val q = place(said)
            assertEquals(said, "Costco", q)
            assertEquals("$said: Google Maps' route to its first match, then the map link", googleRoute(q), links(MapsChoice.search(google, AppPin.OK, organic = false, q, route = true)))
            // Organic Maps installed as well: the app you picked still gets it.
            assertEquals("$said, Organic Maps installed too", googleRoute(q), links(MapsChoice.search(google, AppPin.OK, organic = true, q, route = true)))
        }
    }

    // French, tu. Same head failure (geo: only).
    @Test fun emmeneMoiAuCostcoDemarreLItineraire() {
        for (said in listOf("Emmène-moi au Costco", "Itinéraire vers Costco", "Amène-moi au Costco")) {
            val q = place(said)
            assertEquals(said, "Costco", q)
            assertEquals(said, googleRoute(q), links(MapsChoice.search(google, AppPin.OK, organic = false, q, route = true)))
        }
    }

    // A place of two words goes encoded, the same in both links; a misheard name goes as heard (Google Maps' own search
    // takes it, Robot guesses nothing). Fails on the head: geo: only.
    @Test fun aTwoWordPlaceAndAMisheardOneGoAsSaid() {
        assertEquals(googleRoute("Canadian%20Tire"), links(MapsChoice.search(google, AppPin.OK, organic = false, place("navigate to Canadian Tire"), route = true)))
        assertEquals(googleRoute("Tim%20Hortons"), links(MapsChoice.search(google, AppPin.OK, organic = false, place("Emmène-moi au Tim Hortons"), route = true)))
        assertEquals(googleRoute("Cotsco"), links(MapsChoice.search(google, AppPin.OK, organic = false, place("navigate to Cotsco"), route = true)))
    }

    // Neighbour (passes on the head and must still): Organic Maps, picked or found, keeps its own search then geo:.
    @Test fun organicMapsKeepsItsSearch() {
        val organic = MapsApp(MapsChoice.ORGANIC_MAPS, "c".repeat(64), "Organic Maps")
        val om = listOf(MapsLink("om://search?query=Costco", MapsChoice.ORGANIC_MAPS), MapsLink("geo:0,0?q=Costco", MapsChoice.ORGANIC_MAPS))
        assertEquals(om, links(MapsChoice.search(null, null, organic = true, place("Navigate to Costco"))))
        assertEquals(om, links(MapsChoice.search(organic, AppPin.OK, organic = true, place("Emmène-moi au Costco"))))
    }

    // Neighbour: any other app keeps the map link alone, and a Google Maps someone else re-signed is never opened.
    @Test fun otherAppsAndAReplacedGoogleMapsKeepWhatTheyHave() {
        assertEquals(listOf(MapsLink("geo:0,0?q=Costco", "net.osmand")), links(MapsChoice.search(osmand, AppPin.OK, organic = false, "Costco")))
        assertEquals(MapsPlan.Repick("Google Maps"), MapsChoice.search(google, AppPin.REPLACED, organic = false, "Costco"))
    }

    // Neighbour: Google Maps picked, then uninstalled: Automatic again (Organic Maps' search, else the phone's map link).
    @Test fun googleMapsGoneFallsBackToAutomatic() {
        assertEquals(MapsChoice.ORGANIC_MAPS, links(MapsChoice.search(google, AppPin.GONE, organic = true, "Costco"))[0].pkg)
        assertEquals(listOf(MapsLink("geo:0,0?q=Costco", null)), links(MapsChoice.search(google, AppPin.GONE, organic = false, "Costco")))
    }
}
