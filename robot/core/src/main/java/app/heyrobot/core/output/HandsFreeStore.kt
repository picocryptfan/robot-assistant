// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.output

import app.heyrobot.core.car.CarSettings
import app.heyrobot.core.car.SavedPlace
import app.heyrobot.core.headset.HeadsetSettings
import app.heyrobot.core.readForUpdate
import app.heyrobot.core.writeAtomic
import org.json.JSONObject
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

// Pure (java.io, org.json). Where headset mode and car mode keep what they remember (0.8): files/robot/ next to
// settings.json, which stays schema 13 (their settings have files of their own, as routines' do), each change written
// whole under one lock both app processes take (the PeopleStore pattern): the main app's Settings › Headset and Settings ›
// Car mode, and the :voice process (a headset's first use, your answer to "Is it headphones only you can hear?").
//
//   devices.json   your headsets and cars (DeviceMemory, schema 1); routines' device triggers read it too
//   headset.json   Settings › Headset (HeadsetSettings) and the hands-free Safety & privacy rows (HandsFreeSafety)
//   car.json       Settings › Car mode (CarSettings without the places), and whether car mode is on at all (off)
//   places.json    Home and Work for "navigate home" (SavedPlace): never logged, never sent anywhere
//
// park.json, what 1.0's test builds kept for when you park, is gone with that list: [dropLegacy] deletes one left behind.
//
// A file that can't be read reads as its defaults (devices.json: no device; a damaged one is never written over until you
// change something, and then it is kept aside as devices.json.bad). Nothing here is logged: a device is its number.

/** Settings › Headset's file: the switches and the hands-free Safety & privacy rows. [noticeSeen]: the 0.8 line was closed. */
data class HeadsetFile(val settings: HeadsetSettings = HeadsetSettings(), val safety: HandsFreeSafety = HandsFreeSafety(), val noticeSeen: Boolean = false) {
    fun encode(): String = JSONObject().put("v", VERSION).put("headset", settings.toJson()).put("safety", safety.toJson()).put("notice_seen", noticeSeen).toString()

    companion object {
        const val VERSION = 1

        /** An absent or unreadable file is the defaults: the headset button on, everything else as the design says. */
        fun decode(json: String?): HeadsetFile {
            val o = try { json?.let(::JSONObject) } catch (_: Exception) { null } ?: return HeadsetFile()
            return HeadsetFile(HeadsetSettings.fromJson(o.optJSONObject("headset")), HandsFreeSafety.fromJson(o.optJSONObject("safety")),
                o.optBoolean("notice_seen", false))
        }
    }
}

/**
 * Settings › Car mode's file. [on]: "Car mode" itself, off until you turn it on (and it needs a car to start by itself);
 * [settings]: its rows, the places aside (places.json). car-directions-3 (plan N4): [directionsSeen], the maps app whose
 * navigation notification reached Robot; [directionsRead], the one whose notification read as a turn (Settings' hints).
 */
data class CarFile(val on: Boolean = false, val settings: CarSettings = CarSettings(), val directionsSeen: String? = null, val directionsRead: String? = null) {
    fun encode(): String = JSONObject().put("v", VERSION).put("on", on).put("car", settings.copy(home = null, work = null).toJson()).apply {
        directionsSeen?.let { put("directionsSeen", it) }
        directionsRead?.let { put("directionsRead", it) }
    }.toString()

    companion object {
        /** 2 (polish-car-1): "screenOn" in place of "keepScreenOn"; a version 1 file is read by CarSettings.screenOnOf. */
        const val VERSION = 2

        fun decode(json: String?): CarFile {
            val o = try { json?.let(::JSONObject) } catch (_: Exception) { null } ?: return CarFile()
            return CarFile(o.optBoolean("on", false), CarSettings.fromJson(o.optJSONObject("car")).copy(home = null, work = null),
                o.optString("directionsSeen").ifEmpty { null }, o.optString("directionsRead").ifEmpty { null })
        }
    }
}

/** Home and Work, for "navigate home" and "take me to work". */
data class Places(val home: SavedPlace? = null, val work: SavedPlace? = null) {
    override fun toString(): String = "Places(home=${home != null}, work=${work != null})" // l10n: not text (toString, for the logs)

    fun encode(): String = JSONObject().put("v", VERSION).apply {
        home?.let { put("home", place(it)) }
        work?.let { put("work", place(it)) }
    }.toString()

    companion object {
        const val VERSION = 1

        private fun place(p: SavedPlace) = JSONObject().put("label", p.label).put("lat", p.lat).put("lon", p.lon)

        private fun place(o: JSONObject?): SavedPlace? = o?.let { SavedPlace.of(it.optString("label"), it.optDouble("lat"), it.optDouble("lon")) }

        fun decode(json: String?): Places {
            val o = try { json?.let(::JSONObject) } catch (_: Exception) { null } ?: return Places()
            return Places(place(o.optJSONObject("home")), place(o.optJSONObject("work")))
        }
    }
}

class HandsFreeStore(private val dir: File, private val readFile: (File) -> ByteArray = File::readBytes) {
    private fun f(name: String) = File(dir, name)

    /** Your headsets and cars; none while devices.json is missing, damaged or from a newer Robot. */
    fun devices(): DeviceMemory = (deviceFile() as? DeviceFile.Ok)?.memory ?: DeviceMemory()

    fun deviceFile(): DeviceFile = decodeDevices(read(f(DEVICES)))

    private fun decodeDevices(text: String?): DeviceFile = text?.let(DeviceMemory::decode) ?: DeviceFile.Ok(DeviceMemory())

    /**
     * Reads, changes and writes devices.json under the lock; null when it couldn't (a newer Robot's file, which is left
     * alone, one that can't be read now, or a failed write). A damaged file is kept aside as devices.json.bad before it is replaced.
     */
    fun editDevices(change: (DeviceMemory) -> DeviceMemory): DeviceMemory? = try {
        locked {
            val now = decodeDevices(readNow(f(DEVICES)))
            val memory = when (now) {
                is DeviceFile.Ok -> now.memory
                is DeviceFile.TooNew -> return@locked null
                DeviceFile.Damaged -> DeviceMemory()
            }
            val next = change(memory)
            if (next != memory || now !is DeviceFile.Ok) {
                if (now is DeviceFile.Damaged || (now as? DeviceFile.Ok)?.dropped?.let { it > 0 } == true) f(DEVICES).copyTo(f("$DEVICES.bad"), overwrite = true)
                writeAtomic(f(DEVICES), next.encode())
            }
            next
        }
    } catch (_: Exception) {
        null
    }

    fun headset(): HeadsetFile = HeadsetFile.decode(read(f(HEADSET)))

    fun editHeadset(change: (HeadsetFile) -> HeadsetFile): HeadsetFile? = update({ HeadsetFile.decode(readNow(f(HEADSET))) }, change) { writeAtomic(f(HEADSET), it.encode()) }

    fun car(): CarFile = CarFile.decode(read(f(CAR)))

    fun editCar(change: (CarFile) -> CarFile): CarFile? = update({ CarFile.decode(readNow(f(CAR))) }, change) { writeAtomic(f(CAR), it.encode()) }

    fun places(): Places = Places.decode(read(f(PLACES)))

    fun editPlaces(change: (Places) -> Places): Places? = update({ Places.decode(readNow(f(PLACES))) }, change) { writeAtomic(f(PLACES), it.encode()) }

    /** Car mode's settings with its places: what CarModeMachine, CarNavigate and the call flow read. */
    fun carSettings(): CarSettings = places().let { p -> car().settings.copy(home = p.home, work = p.work) }

    /** Deletes park.json if an earlier 1.0 test build left one (it held what you said, so it doesn't stay behind). */
    fun dropLegacy() {
        try { locked { f(LEGACY_PARK).delete() } } catch (_: Exception) {}
    }

    private fun <T> update(read: () -> T, change: (T) -> T, write: (T) -> Unit): T? = try {
        locked {
            val now = read()
            val next = change(now)
            if (next != now) write(next)
            next
        }
    } catch (_: Exception) {
        null
    }

    /** For showing: a file that can't be read now reads as none. */
    private fun read(file: File): String? = try { readNow(file) } catch (_: Exception) { null }

    /** For an edit: a file that can't be read now throws, so nothing replaces it. */
    private fun readNow(file: File): String? = readForUpdate(file, readFile)?.toString(Charsets.UTF_8)

    private fun <T> locked(block: () -> T): T = synchronized(LOCK) {
        dir.mkdirs()
        FileChannel.open(f(LOCK_FILE).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { ch ->
            val l = ch.lock()
            try { block() } finally { l.release() }
        }
    }

    companion object {
        const val DEVICES = "devices.json"
        const val HEADSET = "headset.json"
        const val CAR = "car.json"
        const val PLACES = "places.json"
        /** 1.0's test builds' "When you park" list: never written now ([dropLegacy]). */
        const val LEGACY_PARK = "park.json"
        const val LOCK_FILE = "handsfree.lock"
        private val LOCK = Any()

        /** Every file it writes (backups and "Delete everything" use the list). */
        val FILES = listOf(DEVICES, HEADSET, CAR, PLACES)
    }
}
