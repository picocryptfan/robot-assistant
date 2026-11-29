// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import app.heyrobot.core.memory.KeyProblem
import app.heyrobot.core.memory.MemoryCipher
import app.heyrobot.core.memory.MemoryKeyException
import javax.crypto.SecretKey

/** History's keys for JVM tests: software keys by alias. [locked] fails the unlock-only key; [gone] as Android's invalidated key. */
class SoftHistoryKeys : MemoryKeys {
    val keys = HashMap<String, SecretKey>()
    var locked = false
    val gone = HashSet<String>()
    var created = 0
    var opens = 0
    /** Thrown by the key fetch itself, as AndroidKeyStoreSpi.engineGetKey does. */
    val refuse = HashMap<String, Throwable>()

    override fun cipher(alias: String, create: Boolean): MemoryCipher? {
        refuse[alias]?.let { throw it }
        val k = keys[alias] ?: if (create) softKey().also { keys[alias] = it; created++ } else return null
        return softGcm(
            alias, k,
            check = {
                if (alias in gone) throw MemoryKeyException(KeyProblem.GONE)
                if (locked && alias == HistoryKeyAliases.UNLOCKED) throw MemoryKeyException(KeyProblem.LOCKED)
            },
            onOpen = { opens++ },
        )
    }

    override fun delete(alias: String) { keys.remove(alias); gone.remove(alias); refuse.remove(alias) }
}
