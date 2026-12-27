// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// The folder that several devices share may be read by others: a server, a service, whoever has the
// share. With a password that all the devices know, what lies there is sealed. A sealed file is
//
//     "RAB1"  salt (16 bytes)  nonce (12 bytes)  AES-256-GCM of the text, with its tag
//
// The key comes from the password and the salt (PBKDF2, HMAC-SHA-256). The first device makes the
// salt, and the others take it from that device's file, so that the same password gives the same key
// on all of them and no list of passwords worked out beforehand fits. Magic and salt are sealed with
// the text: nobody can change them unseen. The password itself is kept nowhere.

/** What a device keeps in place of the password. */
class FolderKey(salt: ByteArray, key: ByteArray) {
    private val salt = salt.copyOf()
    private val key = key.copyOf()

    init {
        require(salt.size == SALT && key.size == KEY)
    }

    /** To be kept in the settings of this device, and read again by [FolderKey.of]. */
    override fun toString() = hex(salt) + ":" + hex(key)

    fun fits(sealed: ByteArray) = saltOf(sealed)?.contentEquals(salt) == true

    /** [text] as it lies in the folder; never the same bytes twice. */
    fun seal(text: String): ByteArray {
        val nonce = ByteArray(NONCE).also(RANDOM::nextBytes)
        val head = MAGIC + salt
        return head + nonce + cipher(Cipher.ENCRYPT_MODE, nonce, head).doFinal(text.toByteArray())
    }

    /**
     * What [seal] was given.
     * @throws Locked if another password sealed it
     * @throws IllegalArgumentException if it has changed on the way
     */
    fun open(sealed: ByteArray): String {
        if (!fits(sealed)) throw Locked()
        val head = sealed.copyOf(MAGIC.size + SALT)
        val nonce = sealed.copyOfRange(head.size, head.size + NONCE)
        return try {
            String(cipher(Cipher.DECRYPT_MODE, nonce, head).doFinal(sealed, head.size + NONCE, sealed.size - head.size - NONCE))
        } catch (e: GeneralSecurityException) {
            // The same salt with another password is told from damage by nothing: the salt is made
            // once and taken over only together with a password that opens a file.
            throw IllegalArgumentException("damaged", e)
        }
    }

    /** Whether [sealed] holds [text]: sealed anew it is never the same bytes. */
    fun holds(sealed: ByteArray, text: String) = try {
        open(sealed) == text
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun cipher(mode: Int, nonce: ByteArray, head: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(head)
    }

    companion object {
        private const val SALT = 16
        private const val KEY = 32
        private const val NONCE = 12
        private val MAGIC = "RAB1".toByteArray()
        private val RANDOM = SecureRandom()

        /** As many as OWASP asked for in 2023; half a second on a phone, once, when the password is typed. */
        private const val ROUNDS = 600_000

        /** Trying a password takes half a second for each salt: whoever fills the folder with files must not stop the device. */
        private const val SALTS = 8

        /** The salt of a sealed file; null if [bytes] are not one. */
        fun saltOf(bytes: ByteArray): ByteArray? =
            if (bytes.size < MAGIC.size + SALT + NONCE + 16 || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) null
            else bytes.copyOfRange(MAGIC.size, MAGIC.size + SALT)

        /**
         * The key of [password] for a folder that holds [sealed] files: with the salt of the first of them
         * that it opens, or with a new one if there is none yet.
         * @throws Locked if there are sealed files and the password opens none of them
         */
        fun of(password: String, sealed: List<ByteArray>): FolderKey {
            val salts = sealed.mapNotNull { file -> saltOf(file)?.let { hex(it) to file } }.distinctBy { it.first }.take(SALTS)
            for ((_, file) in salts) {
                val key = derive(password, saltOf(file)!!)
                try {
                    key.open(file)
                    return key
                } catch (_: IllegalArgumentException) {
                    // Not this password, or not this file.
                }
            }
            if (salts.isNotEmpty()) throw Locked()
            return derive(password, ByteArray(SALT).also(RANDOM::nextBytes))
        }

        internal fun derive(password: String, salt: ByteArray): FolderKey {
            val spec = PBEKeySpec(password.toCharArray(), salt, ROUNDS, KEY * 8)
            try {
                return FolderKey(salt, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
            } finally {
                spec.clearPassword()
            }
        }

        /** What [toString] wrote; null if [text] is not that. */
        fun of(text: String?): FolderKey? {
            val (salt, key) = text?.split(':')?.takeIf { it.size == 2 }?.map { unhex(it) ?: return null } ?: return null
            return if (salt.size == SALT && key.size == KEY) FolderKey(salt, key) else null
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        private fun unhex(text: String): ByteArray? =
            if (text.length % 2 != 0 || !text.all { it in "0123456789abcdef" }) null
            else ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}

/** Sealed with a password that this device does not have. */
class Locked : IllegalArgumentException("sealed with another password")

/** What a file in the shared folder is to this device. */
sealed interface Shared {
    class Read(val reminders: List<Reminder>) : Shared

    /** Cannot be read; perhaps it is just being written. */
    data object Broken : Shared

    /** From a newer RingABell. */
    data object Newer : Shared

    /** Sealed, and this device has no password, or another one. */
    data object Locked : Shared

    /** Not sealed, though this device has a password: not read, or whoever can write there could add reminders. */
    data object Unsealed : Shared
}

/** Reads what another device, or this one, put in the folder; with [key] only what is sealed with it. */
fun shared(bytes: ByteArray, key: FolderKey?): Shared = try {
    val sealed = FolderKey.saltOf(bytes) != null
    when {
        sealed && key == null -> Shared.Locked
        sealed -> Shared.Read(imported(key!!.open(bytes)))
        key != null -> Shared.Unsealed
        else -> Shared.Read(imported(bytes.toString(Charsets.UTF_8)))
    }
} catch (_: Locked) {
    Shared.Locked
} catch (_: de.schliweb.ringabell.core.Newer) {
    Shared.Newer
} catch (_: IllegalArgumentException) {
    Shared.Broken
}

/** The name of a device's file in the folder: sealed or to be read. */
fun sharedName(device: String, sealed: Boolean) = "ringabell-$device." + if (sealed) SEALED else "json"

const val SEALED = "sealed"

/** Whoever has the folder can try passwords as long as they like. */
const val SHORTEST_PASSWORD = 10

/** The device and whether it is sealed, of a file in the folder; null for other files. */
fun sharedFile(name: String): Pair<String, Boolean>? =
    Regex("ringabell-([0-9a-f]{12})\\.(json|$SEALED)").matchEntire(name)?.let { it.groupValues[1] to (it.groupValues[2] == SEALED) }
