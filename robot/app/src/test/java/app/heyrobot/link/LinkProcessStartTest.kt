package app.heyrobot.link

import app.heyrobot.core.link.SpoolStore
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** r2r-msg-2-d F2: RobotApp calls LinkProcessStart in every process; only :link gets the push receiver's store hook. */
class LinkProcessStartTest {
    @After fun reset() { SpoolStore.records = null }

    @Test fun onlyLinkSetsTheReceiversStoreHook() {
        SpoolStore.records = null
        LinkProcessStart.start("ai.robot_app")
        assertNull("the main process sets no hook", SpoolStore.records)
        LinkProcessStart.start("ai.robot_app:voice")
        assertNull(":voice sets no hook", SpoolStore.records)
        LinkProcessStart.start("ai.robot_app:link")
        assertNotNull(":link sets it", SpoolStore.records)
    }
}
