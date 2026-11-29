// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import app.heyrobot.R
import app.heyrobot.core.output.CarFile
import app.heyrobot.people.DirectionsTap
import org.junit.Assert.assertEquals
import org.junit.Test

/** car-directions-3 (review 7, hint 3): the hint under Directions, in the plan's order (N4, N1). */
class CarDirectionsHintTest {
    @Test fun theHintFollowsAccessThenOngoingThenReading() {
        assertEquals(R.string.car_directions_access, directionsHint(granted = false, seen = true, read = true))
        assertEquals(R.string.car_directions_ongoing, directionsHint(granted = true, seen = false, read = false))
        assertEquals(R.string.car_directions_unread, directionsHint(granted = true, seen = true, read = false))
        assertEquals(null, directionsHint(granted = true, seen = true, read = true))
    }

    /** car-directions-3-c (review Low 1): a new process reads seen and read from car.json, for your maps app as it is now. */
    @Test fun aFreshProcessTakesSeenAndReadFromCarJson() {
        val maps = "com.example.maps"
        fun hint(c: CarFile, pkg: String?) = DirectionsTap.seenRead(CarFile.decode(c.encode()), pkg).let { (s, r) -> directionsHint(granted = true, seen = s, read = r) }
        assertEquals(null, hint(CarFile(on = true, directionsSeen = maps, directionsRead = maps), maps))
        assertEquals(R.string.car_directions_unread, hint(CarFile(directionsSeen = maps), maps))
        assertEquals(R.string.car_directions_ongoing, hint(CarFile(directionsSeen = maps, directionsRead = maps), "com.example.other"))
        assertEquals(R.string.car_directions_ongoing, hint(CarFile(directionsSeen = maps, directionsRead = maps), null))
        assertEquals(R.string.car_directions_ongoing, hint(CarFile.decode("""{"v":1,"on":true}"""), maps))
    }
}
