// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice

// Pure. Settings › Car mode › Add your car: the Bluetooth devices Android lists now (paired
// and connected: AudioManager's outputs, A2DP and SCO of one car counting once), cars Bluetooth says are cars first, and
// what car mode's switch and status rows say.

/** One device "Add your car" offers: [seen] as Android listed it, [suggested] when Bluetooth says car audio or hands-free. */
data class CarCandidate(val seen: SeenDevice, val suggested: Boolean) {
    override fun toString(): String = "CarCandidate(suggested=$suggested)" // l10n: not text (toString, for the logs)
}

object CarSetup {
    /**
     * The connected Bluetooth audio devices that aren't remembered as a car yet, one per physical device (its call entry,
     * SCO, before its media entry: a car's microphone is its call route), cars first. A device remembered as a headset can
     * still be added (it becomes a car, never private again).
     */
    fun candidates(devices: List<SeenDevice>, memory: DeviceMemory): List<CarCandidate> {
        val bt = devices.filter { it.sink && it.type.bluetooth && it.type != RouteType.BLE_BROADCAST && it.type != RouteType.HEARING_AID && it.tail != null }
        val one = mutableListOf<SeenDevice>()
        for (d in bt.sortedBy { if (it.type == RouteType.BT_SCO) 0 else 1 }) if (one.none { it.samePhysical(d) }) one += d
        return one.filter { memory.find(it, DeviceRole.CAR) == null }
            .map { CarCandidate(it, it.btClass.carLike) }
            .sortedByDescending { it.suggested }
    }

    /** Settings › Car mode's summary row: "Off", "On · no car added", "On · 1 car", "On · 2 cars". */
    fun summary(on: Boolean, memory: DeviceMemory): String = summaryText(on, memory).en()

    /** 1.1: [summary] without a language yet (Settings' row shows it in the menus' language). */
    fun summaryText(on: Boolean, memory: DeviceMemory): Phrase {
        if (!on) return HandsFreeStrings.summaryOff()
        val n = memory.cars.count { it.enabled }
        return HandsFreeStrings.summaryOn("cars" to if (n == 0) HandsFreeStrings.noCar() else HandsFreeStrings.cars(n))
    }

    /**
     * A place typed or pasted as coordinates ("45.5017, -73.5673", "geo:45.5017,-73.5673", Organic Maps' "Copy
     * coordinates"), or null when it isn't one on the globe. Addresses aren't looked up here: Settings › Car mode › Places
     * takes coordinates or where the phone is now.
     */
    fun coordinates(text: String): Pair<Double, Double>? {
        val m = Regex("""^\s*(?:geo:)?\s*(-?\d{1,2}(?:\.\d+)?)\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)\s*(?:\?.*)?$""").find(text.trim()) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }

    /** Car mode can start by itself: on, with a car added (by voice or the screen's button it can start without one). */
    fun startsByItself(on: Boolean, s: CarSettings, memory: DeviceMemory): Boolean = on && s.startOnConnect && CarSettings.hasCar(memory)
}

/** "What's next" in the car: today's next event only, in one short sentence. */
object WhatsNext {
    /** polish-car-8 C-8.2: an event under way this long or less is still the one named ("Now: …"); later, the next one is. */
    const val JUST_STARTED_MS = 10 * 60_000L

    /**
     * The next event in [events] (CalendarEvent) at [now] as one line, written (« 17 h 30 »: the pane shows it, and the
     * voice reads its time as « 17 heures 30 », voice PieceText); a line saying so when none is left.
     */
    fun line(events: List<app.heyrobot.core.CalendarEvent>, now: java.time.ZonedDateTime, lang: app.heyrobot.core.i18n.Lang): String =
        lineText(events, now, lang).render(app.heyrobot.core.i18n.Langs.of(lang))

    /**
     * [line] as the voice says it (« Prochain: Dentiste à 17 heures 30. »): every engine gets the voice's form, since only
     * Kokoro's and Kitten's pieces pass voice PieceText; the system's and the other engines would read « h » as a letter.
     */
    fun said(events: List<app.heyrobot.core.CalendarEvent>, now: java.time.ZonedDateTime, lang: app.heyrobot.core.i18n.Lang): String =
        app.heyrobot.core.output.spoken(lineText(events, now, lang), lang)

    /** 1.1: [line] without a language yet, its time already in [lang]'s words ("9:30 AM", « 9 h 30 »). */
    fun lineText(events: List<app.heyrobot.core.CalendarEvent>, now: java.time.ZonedDateTime, lang: app.heyrobot.core.i18n.Lang): Phrase {
        val nowMs = now.toInstant().toEpochMilli()
        // polish-car-8 C-8.2: the next event to start, not a long one under way (a shift); the one under way only when it
        // just started or nothing else is coming.
        val left = events.filter { !it.allDay && it.end > nowMs }
        val coming = left.filter { it.begin > nowMs }.minByOrNull { it.begin }
        val under = left.filter { it.begin <= nowMs }.maxByOrNull { it.begin }
        val e = (if (under != null && (coming == null || nowMs - under.begin <= JUST_STARTED_MS)) under else coming)
            ?: return HandsFreeStrings.nothingElse()
        val t = java.time.Instant.ofEpochMilli(e.begin).atZone(now.zone).toLocalTime()
        val title: Any = e.title.replace(Regex("\\s+"), " ").trim().take(80).ifEmpty { null } ?: HandsFreeStrings.anEvent()
        // A whole hour in French is « 17 h », never « 17 h 00 ».
        val time = if (lang == app.heyrobot.core.i18n.Lang.FR) (if (t.minute == 0) "${t.hour} h" else "${t.hour} h ${"%02d".format(t.minute)}")
            else java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US).format(t)
        val place = e.location?.replace(Regex("\\s+"), " ")?.trim()?.take(80)?.ifEmpty { null }
        return when {
            e.begin <= nowMs -> HandsFreeStrings.nowEvent("title" to title)
            place != null -> HandsFreeStrings.nextEventAt("title" to title, "time" to time, "place" to place)
            else -> HandsFreeStrings.nextEvent("title" to title, "time" to time)
        }
    }
}
