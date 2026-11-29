package app.heyrobot.sys

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Software AES-256 keys in place of the Keystore's: [failure], while set, is thrown by every lookup; [deleted] records each delete. */
internal class SoftSecretKeys : SecretKeys {
    val held = HashMap<String, SecretKey>()
    val deleted = mutableListOf<String>()
    var failure: Throwable? = null

    override fun get(alias: String): SecretKey? {
        failure?.let { throw it }
        return held[alias]
    }

    override fun create(alias: String): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { held[alias] = it }

    override fun delete(alias: String) {
        deleted += alias
        held.remove(alias)
    }
}
