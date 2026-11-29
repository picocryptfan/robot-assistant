package app.heyrobot.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

// fix-143-rc1 (review-143-rc1 L5): a failed card's line says it failed whatever its detail reads like (screen and TalkBack).
class CardStatusLineTest {
    @Test fun aFailedCardSaysItFailedWhateverItsDetail() {
        assertEquals("Failed. That time has passed.", statusLine("Failed", "That time has passed."))
        assertEquals("Failed. Try again in a minute", statusLine("Failed", "Try again in a minute"))
        assertEquals("Failed. No signal", statusLine("Failed", "no signal"))
        assertEquals("Failed", statusLine("Failed", null))
    }
}
