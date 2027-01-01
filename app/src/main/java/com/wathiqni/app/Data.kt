package com.wathiqni.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class Account(
    val issuer: String, val user: String, val secret: String,
    val digits: Int = 6, val period: Int = 30, val algo: String = "SHA1"
) {
    val id get() = "$issuer|$user|$secret"

    fun code(millis: Long): String {
        val mac = Mac.getInstance("Hmac$algo")
        mac.init(SecretKeySpec(base32(secret), "Hmac$algo"))
        val h = mac.doFinal(ByteBuffer.allocate(8).putLong(millis / 1000 / period).array())
        val o = h.last().toInt() and 15
        val n = ByteBuffer.wrap(h, o, 4).int and Int.MAX_VALUE
        var mod = 1L
        repeat(digits) { mod *= 10 }
        return (n % mod).toString().padStart(digits, '0')
    }
}

private const val ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

fun clean(s: String) = s.uppercase().filterNot { it.isWhitespace() || it == '-' || it == '=' }

fun base32(s: String): ByteArray {
    var buf = 0
    var bits = 0
    val out = mutableListOf<Byte>()
    for (c in s) {
        val v = ABC.indexOf(c)
        require(v >= 0)
        buf = (buf shl 5) or v
        bits += 5
        if (bits >= 8) { bits -= 8; out.add((buf shr bits).toByte()) }
    }
    return out.toByteArray()
}

fun account(issuer: String, user: String, secret: String, digits: Int = 6, period: Int = 30, algo: String = "SHA1"): Account {
    val s = clean(secret)
    require(base32(s).isNotEmpty() && digits in 6..8 && period > 0 && algo in listOf("SHA1", "SHA256", "SHA512"))
    return Account(issuer.trim().ifEmpty { "حساب" }, user.trim(), s, digits, period, algo)
}

fun parseUri(text: String): Account {
    val u = Uri.parse(text.trim())
    require(u.scheme == "otpauth" && u.host == "totp")
    val label = u.path.orEmpty().removePrefix("/")
    val issuer = u.getQueryParameter("issuer") ?: label.substringBefore(':', "")
    val user = label.substringAfter(':')
    return account(
        issuer.ifEmpty { user }, user, u.getQueryParameter("secret").orEmpty(),
        u.getQueryParameter("digits")?.toInt() ?: 6, u.getQueryParameter("period")?.toInt() ?: 30,
        u.getQueryParameter("algorithm")?.uppercase() ?: "SHA1"
    )
}

fun toJson(list: List<Account>) = JSONArray(list.map {
    JSONObject().put("i", it.issuer).put("u", it.user).put("s", it.secret)
        .put("d", it.digits).put("p", it.period).put("a", it.algo)
}).toString()

fun fromJson(s: String): List<Account> {
    val a = JSONArray(s)
    return (0 until a.length()).map {
        val o = a.getJSONObject(it)
        account(o.getString("i"), o.getString("u"), o.getString("s"), o.getInt("d"), o.getInt("p"), o.getString("a"))
    }
}

class Store(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context, "vault",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    var accounts: List<Account>
        get() = fromJson(prefs.getString("a", "[]")!!)
        set(v) { prefs.edit().putString("a", toJson(v)).apply() }
    var lock: Boolean
        get() = prefs.getBoolean("lock", false)
        set(v) { prefs.edit().putBoolean("lock", v).apply() }
}

private fun cipher(mode: Int, pass: String, salt: ByteArray, iv: ByteArray): Cipher {
    val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        .generateSecret(PBEKeySpec(pass.toCharArray(), salt, 200_000, 256)).encoded
    return Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    }
}

private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

fun encrypt(list: List<Account>, pass: String): String {
    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val data = cipher(Cipher.ENCRYPT_MODE, pass, salt, iv).doFinal(toJson(list).toByteArray())
    return JSONObject().put("salt", b64(salt)).put("iv", b64(iv)).put("data", b64(data)).toString()
}

fun decrypt(text: String, pass: String): List<Account> {
    val o = JSONObject(text)
    val c = cipher(Cipher.DECRYPT_MODE, pass, unb64(o.getString("salt")), unb64(o.getString("iv")))
    return fromJson(String(c.doFinal(unb64(o.getString("data")))))
}
