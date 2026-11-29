// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import app.heyrobot.core.memory.KeyProblem
import app.heyrobot.core.memory.MemoryCipher
import app.heyrobot.core.memory.MemoryKeyException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A fresh software AES-256 key, as the Keystore would make. */
internal fun softKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

/**
 * The AES-256-GCM cipher the software key fakes share: a 12-byte IV ahead of the sealed bytes, a bad tag read as
 * BAD_DATA. [check] runs first in seal and open (the fake's locked and gone switches); [beforeSeal] after it in seal;
 * [onOpen] before it in open.
 */
internal fun softGcm(
    alias: String,
    key: SecretKey,
    check: () -> Unit,
    beforeSeal: (aad: ByteArray) -> Unit = {},
    onOpen: () -> Unit = {},
): MemoryCipher = object : MemoryCipher {
    override val alias = alias
    override fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        check()
        beforeSeal(aad)
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }
    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray {
        onOpen()
        check()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
        c.updateAAD(aad)
        return try { c.doFinal(sealed, 12, sealed.size - 12) } catch (e: AEADBadTagException) { throw MemoryKeyException(KeyProblem.BAD_DATA, e) }
    }
}
