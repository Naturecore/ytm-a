package com.ytma.app.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the login session encrypted with AES-GCM, the key kept in the Android Keystore (not exportable).
 * The file lives only in the app's private directory and is excluded from backups (see data_extraction_rules).
 */
class CookieVault(context: Context) {
    private val file = File(context.filesDir, "session.bin")

    fun load(): Session? {
        if (!file.exists()) return null
        return try {
            val bytes = file.readBytes()
            val iv = bytes.copyOfRange(0, IV_LEN)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            val obj = Json.parseToJsonElement(String(cipher.doFinal(bytes, IV_LEN, bytes.size - IV_LEN))).jsonObject
            Session(
                cookie = obj["cookie"]!!.jsonPrimitive.content,
                sessionIndex = obj["index"]?.jsonPrimitive?.int ?: 0,
                pageId = obj["page"]?.jsonPrimitive?.contentOrNull,
            )
        } catch (e: Exception) {
            // Key lost (e.g. screen lock changed on some devices) or file corrupt: treat as signed out.
            Log.w(TAG, "could not read the saved session: ${e.javaClass.simpleName}")
            clear()
            null
        }
    }

    fun save(s: Session) {
        val plain = buildJsonObject {
            put("cookie", s.cookie)
            put("index", s.sessionIndex)
            s.pageId?.let { put("page", it) }
        }.toString().toByteArray()
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val out = cipher.iv + cipher.doFinal(plain)
        val tmp = File(file.parentFile, "session.bin.tmp")
        tmp.writeBytes(out)
        tmp.renameTo(file)
    }

    /** Delete the file and the Keystore key too: any leftover data can no longer be decrypted. */
    fun clear() {
        file.delete()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        (keyStore().getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val TAG = "CookieVault"
        const val ALIAS = "ytma_session"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
