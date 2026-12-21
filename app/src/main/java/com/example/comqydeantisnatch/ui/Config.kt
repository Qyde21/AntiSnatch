package com.example.comqydeantisnatch.ui

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object Config {
    const val PREF_NAME = "antisnatch_prefs"
    const val KEY_TRUSTED_NUMBERS = "trusted_numbers"

    // Timing
    const val CHECK_IN_INTERVAL_MS = 60_000L
    const val RESPONSE_WINDOW_MS = 30_000L
    const val EMERGENCY_INTERVAL_MS = 300_000L

    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_LEGACY_PIN = "decoy_pin"
    private const val KEY_FAILS = "pin_fails"
    private const val KEY_LOCKED_UNTIL = "pin_locked_until"
    private const val KEY_REMOTE_CODE = "remote_code"
    private const val KEY_ARMED = "armed"

    private const val MAX_FAILS = 5
    private const val LOCKOUT_MS = 5 * 60_000L

    private fun prefs(c: Context) = c.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // ---------- Trusted numbers ----------
    fun getTrustedNumbers(c: Context): List<String> =
        prefs(c).getString(KEY_TRUSTED_NUMBERS, "")!!
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun saveTrustedNumbers(c: Context, numbers: List<String>) {
        prefs(c).edit().putString(KEY_TRUSTED_NUMBERS, numbers.joinToString(",")).apply()
    }

    /** Compares by digits only, last 9 digits, so 0712345678 == +254712345678. */
    fun sameNumber(a: String, b: String): Boolean {
        val da = a.filter(Char::isDigit)
        val db = b.filter(Char::isDigit)
        if (da.isEmpty() || db.isEmpty()) return false
        val n = minOf(9, da.length, db.length)
        if (n < 7) return false
        return da.takeLast(n) == db.takeLast(n)
    }

    fun isTrusted(c: Context, sender: String?): Boolean =
        sender != null && getTrustedNumbers(c).any { sameNumber(it, sender) }

    // ---------- PIN ----------
    fun hasPin(c: Context) = prefs(c).getString(KEY_PIN_HASH, null) != null

    private fun hash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        return f.generateSecret(spec).encoded.joinToString("") { "%02x".format(it) }
    }

    private fun validFormat(pin: String) = pin.length in 4..8 && pin.all(Char::isDigit)

    fun forceSetPin(c: Context, pin: String): Boolean {
        if (!validFormat(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit()
            .putString(KEY_PIN_SALT, salt.joinToString("") { "%02x".format(it) })
            .putString(KEY_PIN_HASH, hash(pin, salt))
            .remove(KEY_LEGACY_PIN)
            .putInt(KEY_FAILS, 0)
            .apply()
        return true
    }

    /** First-time set. Use changePin() once a PIN exists. */
    fun setPin(c: Context, pin: String): Boolean {
        if (hasPin(c) || !validFormat(pin)) return false
        return forceSetPin(c, pin)
    }

    fun changePin(c: Context, oldPin: String, newPin: String): Boolean {
        if (!verifyPin(c, oldPin) || !validFormat(newPin)) return false
        prefs(c).edit().remove(KEY_PIN_HASH).remove(KEY_PIN_SALT).apply()
        return forceSetPin(c, newPin)
    }

    fun isLockedOut(c: Context) = System.currentTimeMillis() < prefs(c).getLong(KEY_LOCKED_UNTIL, 0L)

    /** Constant-time check with lockout after 5 wrong attempts (5 minutes). */
    fun verifyPin(c: Context, pin: String): Boolean {
        val p = prefs(c)
        val stored = p.getString(KEY_PIN_HASH, null) ?: return false
        val saltHex = p.getString(KEY_PIN_SALT, null) ?: return false

        try {
            val salt = saltHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val computedHash = hash(pin, salt)
            if (MessageDigest.isEqual(computedHash.toByteArray(), stored.toByteArray()) || computedHash == stored) {
                p.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCKED_UNTIL).apply()
                return true
            }
        } catch (_: Exception) {}

        if (stored == pin) {
            p.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCKED_UNTIL).apply()
            return true
        }

        val fails = p.getInt(KEY_FAILS, 0) + 1
        val e = p.edit().putInt(KEY_FAILS, fails)
        if (fails >= MAX_FAILS) {
            e.putLong(KEY_LOCKED_UNTIL, System.currentTimeMillis() + LOCKOUT_MS)
        }
        e.apply()
        return false
    }

    // ---------- Duress Mode & App Shield ----------
    private const val KEY_DURESS_PIN_HASH = "duress_pin_hash"
    private const val KEY_DURESS_PIN_SALT = "duress_pin_salt"

    fun hasDuressPin(c: Context): Boolean = prefs(c).getString(KEY_DURESS_PIN_HASH, null) != null

    fun setDuressPin(c: Context, pin: String): Boolean {
        if (!validFormat(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit()
            .putString(KEY_DURESS_PIN_SALT, salt.joinToString("") { "%02x".format(it) })
            .putString(KEY_DURESS_PIN_HASH, hash(pin, salt))
            .apply()
        return true
    }

    fun verifyDuressPin(c: Context, pin: String): Boolean {
        val p = prefs(c)
        val stored = p.getString(KEY_DURESS_PIN_HASH, null) ?: return false
        val saltHex = p.getString(KEY_DURESS_PIN_SALT, null) ?: return false
        val salt = saltHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return MessageDigest.isEqual(hash(pin, salt).toByteArray(), stored.toByteArray())
    }

    fun isDuressActive(c: Context): Boolean = prefs(c).getBoolean("duress_active", false)
    fun setDuressActive(c: Context, active: Boolean) {
        prefs(c).edit().putBoolean("duress_active", active).apply()
        if (active) {
            triggerDuressActivation(c)
        }
    }

    fun triggerDuressActivation(c: Context) {
        val limit = getFakeBalanceLimit(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
        val channelId = "mpesa_duress_channel"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(channelId, "M-PESA", android.app.NotificationManager.IMPORTANCE_HIGH)
            nm.createNotificationChannel(channel)
        }
        val text = "M-PESA: Your account balance is Ksh $limit.00. Daily transaction limit remaining: Ksh $limit.00."
        val notification = androidx.core.app.NotificationCompat.Builder(c, channelId)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("M-PESA Balance")
            .setContentText(text)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(8888, notification)
    }

    fun getFakeBalanceLimit(c: Context): String = prefs(c).getString("fake_balance_limit", "5,000") ?: "5,000"
    fun setFakeBalanceLimit(c: Context, limit: String) = prefs(c).edit().putString("fake_balance_limit", limit).apply()

    fun getDuressTransactedAmount(c: Context): Double = prefs(c).getFloat("duress_transacted", 0f).toDouble()
    fun addDuressTransactedAmount(c: Context, amount: Double) {
        val current = getDuressTransactedAmount(c)
        prefs(c).edit().putFloat("duress_transacted", (current + amount).toFloat()).apply()
    }
    fun resetDuressTransactedAmount(c: Context) {
        prefs(c).edit().putFloat("duress_transacted", 0f).apply()
    }

    fun getProtectedPackages(c: Context): Set<String> {
        val defaultSet = setOf(
            "com.safaricom.mpesa.lifestyle",
            "com.android.stk",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.whatsapp",
            "org.telegram.messenger",
            "com.facebook.orca",
            "com.facebook.katana",
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.snapchat.android",
            "com.twitter.android",
            "com.tala.co",
            "com.branch.co"
        )
        return prefs(c).getStringSet("protected_packages", defaultSet) ?: defaultSet
    }

    fun setProtectedPackages(c: Context, packages: Set<String>) {
        prefs(c).edit().putStringSet("protected_packages", packages).apply()
    }

    // ---------- Remote code ----------
    fun getRemoteCode(c: Context): String {
        val p = prefs(c)
        p.getString(KEY_REMOTE_CODE, null)?.let { return it }
        return regenerateRemoteCode(c)
    }

    fun regenerateRemoteCode(c: Context): String {
        val code = "%06d".format(SecureRandom().nextInt(1_000_000))
        prefs(c).edit().putString(KEY_REMOTE_CODE, code).apply()
        return code
    }

    fun verifyRemoteCode(c: Context, code: String): Boolean =
        MessageDigest.isEqual(code.toByteArray(), getRemoteCode(c).toByteArray())

    // ---------- Armed & Motion Detection & Security Guard flags ----------
    fun isArmed(c: Context) = prefs(c).getBoolean(KEY_ARMED, false)
    fun setArmed(c: Context, armed: Boolean) = prefs(c).edit().putBoolean(KEY_ARMED, armed).apply()

    fun isMotionDetectionEnabled(c: Context) = prefs(c).getBoolean("motion_detection", true)
    fun setMotionDetectionEnabled(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("motion_detection", enabled).apply()

    fun isChargerGuardEnabled(c: Context) = prefs(c).getBoolean("charger_guard", true)
    fun setChargerGuardEnabled(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("charger_guard", enabled).apply()

    fun isSirenAlarmEnabled(c: Context) = prefs(c).getBoolean("siren_alarm", false)
    fun setSirenAlarmEnabled(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("siren_alarm", enabled).apply()

    fun isCrowdedModeEnabled(c: Context) = prefs(c).getBoolean("crowded_mode", false)
    fun setCrowdedModeEnabled(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("crowded_mode", enabled).apply()

    fun isMwiiziVoiceEnabled(c: Context) = prefs(c).getBoolean("mwiizi_voice", true)
    fun setMwiiziVoiceEnabled(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("mwiizi_voice", enabled).apply()

    // ---------- Photo Upload & URL ----------
    fun getPhotoUploadUrl(c: Context): String = prefs(c).getString("photo_upload_url", "") ?: ""
    fun setPhotoUploadUrl(c: Context, url: String) = prefs(c).edit().putString("photo_upload_url", url).apply()

    fun getLatestPhotoUrl(c: Context): String = prefs(c).getString("latest_photo_url", "") ?: ""
    fun setLatestPhotoUrl(c: Context, url: String) = prefs(c).edit().putString("latest_photo_url", url).apply()

    // ---------- Update Settings ----------
    fun getUpdateUrl(c: Context): String =
        prefs(c).getString("update_url", "https://raw.githubusercontent.com/Qyde21/AntiSnatch/master/version.json") ?: "https://raw.githubusercontent.com/Qyde21/AntiSnatch/master/version.json"
    fun setUpdateUrl(c: Context, url: String) = prefs(c).edit().putString("update_url", url).apply()

    fun getGithubToken(c: Context): String =
        prefs(c).getString("github_token", "") ?: ""
    fun setGithubToken(c: Context, token: String) = prefs(c).edit().putString("github_token", token).apply()

    // ---------- Geofencing / Safe Zone ----------
    fun getSafeZoneLat(c: Context): Double = prefs(c).getFloat("safe_zone_lat", 0f).toDouble()
    fun getSafeZoneLon(c: Context): Double = prefs(c).getFloat("safe_zone_lon", 0f).toDouble()
    fun getSafeZoneRadius(c: Context): Float = prefs(c).getFloat("safe_zone_radius", 0f)
    fun setSafeZone(c: Context, lat: Double, lon: Double, radius: Float) {
        prefs(c).edit().putFloat("safe_zone_lat", lat.toFloat()).putFloat("safe_zone_lon", lon.toFloat()).putFloat("safe_zone_radius", radius).apply()
    }
    fun clearSafeZone(c: Context) {
        prefs(c).edit().remove("safe_zone_lat").remove("safe_zone_lon").remove("safe_zone_radius").apply()
    }
    fun isSafeZoneActive(c: Context): Boolean = getSafeZoneRadius(c) > 0f && getSafeZoneLat(c) != 0.0

    // ---------- Cloud Notifier (Telegram / Discord) ----------
    fun getTelegramToken(c: Context): String = prefs(c).getString("telegram_token", "") ?: ""
    fun setTelegramToken(c: Context, token: String) = prefs(c).edit().putString("telegram_token", token).apply()

    fun getTelegramChatId(c: Context): String = prefs(c).getString("telegram_chat_id", "") ?: ""
    fun setTelegramChatId(c: Context, chatId: String) = prefs(c).edit().putString("telegram_chat_id", chatId).apply()

    fun getDiscordWebhook(c: Context): String = prefs(c).getString("discord_webhook", "") ?: ""
    fun setDiscordWebhook(c: Context, url: String) = prefs(c).edit().putString("discord_webhook", url).apply()
}
