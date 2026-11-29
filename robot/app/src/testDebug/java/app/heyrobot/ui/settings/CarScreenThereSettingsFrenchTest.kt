// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import app.heyrobot.core.output.BtClass
import app.heyrobot.core.output.CarFile
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.Places
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.sys.HandsFreeFacts

import app.heyrobot.ui.testing.inDialog
import app.heyrobot.ui.testing.onRow
import app.heyrobot.ui.testing.scrollToText
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.internal.TimeLimitedStatement
import androidx.compose.ui.test.junit4.v2.createComposeRule

private const val KEEP = "Garder l’écran allumé"
private const val THEME = "Thème"

/** polish-car-1, C-1.2 and C-1.3 in Paramètres › Mode auto, in French (tu). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
class CarScreenThereSettingsFrenchTest {
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()
    private var saved: CarFile? = null

    /** Settings › Car mode with your car added and car.json saying [car]. */
    private fun page(car: String) {
        val memory = DeviceMemory().remember(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34", BtClass.CAR_AUDIO), DeviceRole.CAR, 10)!!.first
        val facts = HandsFreeFacts(false, false, false, organicMaps = true, buttonHandlers = emptyMap())
        val act = HandsFreeActions(headset = {}, car = { saved = it }, places = {}, devices = {}, callAfterYes = {}, ask = {}, openDndAccess = {}, open = {})
        val file = CarFile.decode("""{"v":1,"on":true,"car":$car}""")
        rule.show { CarSettingsScreen(CarPageData(file, Places(), memory, facts = facts), act, SnackbarHostState(), onBack = {}) }
        rule.scrollToText(KEEP)
    }

    // C-1.2: fails on the base: the row is an on/off switch, so a tap gives no Jamais / Pendant la recharge / Toujours choice.
    @Test fun keepTheScreenOnOffersThreeChoices() {
        page("{}")
        rule.onRow(KEEP).performClick()
        rule.inDialog("Pendant la recharge").assertExists()
        rule.inDialog("Toujours").assertExists()
        rule.inDialog("Jamais").performClick()
        val json = saved?.encode().orEmpty()
        assertTrue("car.json keeps the choice: $json", json.contains("\"screenOn\":\"NEVER\""))
    }

    // C-1.2 (the user's yes, question 1): fails on the base: with nothing saved the switch is off, not Pendant la recharge.
    @Test fun withNothingSavedTheScreenStaysOnWhileCharging() {
        page("{}")
        rule.onRow(KEEP).assert(hasText("Pendant la recharge"))
    }

    // C-1.2: fails on the base: a saved true shows the switch's own words, not Toujours.
    @Test fun aSavedOnReadsAsAlways() {
        page("""{"keepScreenOn":true}""")
        rule.onRow(KEEP).assert(hasText("Toujours"))
    }

    // C-1.2 (the user's yes, question 1): fails on the base: a saved false (1.4's untouched default) shows Off, not Pendant la recharge.
    @Test fun aSavedOffReadsAsWhileCharging() {
        page("""{"keepScreenOn":false}""")
        rule.onRow(KEEP).assert(hasText("Pendant la recharge"))
    }

    // C-1.3: fails on the base: the Car screen group has no Thème row, so the car screen can only follow the phone.
    @Test fun theCarScreenIsDarkUnlessYouChooseToFollowThePhone() {
        page("{}")
        rule.scrollToText(THEME)
        rule.onRow(THEME).assert(hasText("Sombre")).performClick()
        rule.inDialog("Suivre le téléphone").assertExists()
        rule.inDialog("Sombre").assertExists()
    }
}
