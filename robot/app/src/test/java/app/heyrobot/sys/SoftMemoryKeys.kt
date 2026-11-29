// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import app.heyrobot.core.memory.KeyProblem
import app.heyrobot.core.memory.MemoryCipher
import app.heyrobot.core.memory.MemoryKeyException
import javax.crypto.SecretKey

/**
 * Memory's keys for JVM tests: software AES-256-GCM keys by alias, standing in for the Keystore's. [locked]: the
 * unlock-only key fails as the Keystore's does on a locked phone; [busy]: every lookup throws, as a Keystore that can't
 * answer now.
 */
class SoftMemoryKeys : MemoryKeys {
    val keys = HashMap<String, SecretKey>()
    var locked = false
    var busy = false
    /** Thrown by the key fetch itself, as AndroidKeyStoreSpi.engineGetKey does. */
    var refuse: Throwable? = null
    var created = 0

    override fun cipher(alias: String, create: Boolean): MemoryCipher? {
        if (busy) throw IllegalStateException("keystore busy")
        refuse?.let { throw it }
        val k = keys[alias] ?: if (create) softKey().also { keys[alias] = it; created++ } else return null
        return softGcm(alias, k, check = { if (locked && alias == MemoryKeyAliases.UNLOCKED) throw MemoryKeyException(KeyProblem.LOCKED) })
    }
    override fun delete(alias: String) { keys.remove(alias) }
}
