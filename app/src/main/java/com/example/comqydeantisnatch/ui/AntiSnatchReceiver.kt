package com.example.comqydeantisnatch.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat

class AntiSnatchReceiver : BroadcastReceiver() {

    companion object {
        const val TAG = "AntiSnatchReceiver"
        const val ACTION_SIM_STATE_CHANGED = "android.telephony.action.SIM_CARD_STATE_CHANGED"
        const val EXTRA_SIM_STATE = "android.telephony.extra.SIM_STATE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> handleSms(context, intent)
            ACTION_SIM_STATE_CHANGED -> handleSim(context, intent)
            Intent.ACTION_POWER_DISCONNECTED -> handlePowerDisconnected(context)
            "android.provider.Telephony.SECRET_CODE" -> {
                Log.i(TAG, "Secret dialer code dialed! Opening Anti-Snatch...")
                val i = Intent(context, com.example.comqydeantisnatch.MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                try { context.startActivity(i) } catch (_: Exception) {}
            }
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.LOCKED_BOOT_COMPLETED" -> handleBoot(context)
        }
    }

    private fun handleBoot(context: Context) {
        Log.w(TAG, "Device booted up!")
        if (Config.isArmed(context) || Config.hasPin(context)) {
            Log.w(TAG, "Protection was active on boot. Instantly jumping to decoy screen.")
            val decoyIntent = Intent(context, DecoyActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            context.startActivity(decoyIntent)
            startPanic(context, "boot_while_armed")
        }
    }

    private fun handleSms(context: Context, intent: Intent) {
        for (msg in Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return) {
            val sender = msg.originatingAddress ?: continue
            val body = msg.messageBody?.trim() ?: continue

            // 0. M-PESA Balance Masking in Duress Mode
            if (Config.isDuressActive(context) && (sender.contains("MPESA", ignoreCase = true) || sender.contains("M-PESA", ignoreCase = true))) {
                val fakeLimit = Config.getFakeBalanceLimit(context)
                val maskedBody = maskMpesaBalance(body, fakeLimit)
                if (maskedBody != body) {
                    Log.w(TAG, "M-PESA SMS balance masked for Duress Mode: $fakeLimit")
                    showMaskedMpesaNotification(context, sender, maskedBody)
                    try { abortBroadcast() } catch (_: Exception) {}
                    continue
                }
            }

            // 1. Detect incoming Emergency SOS SMS -> Trigger vigorous alarm on recipient phone
            if (body.contains("Anti-Snatch Alert!", ignoreCase = true) || body.contains("[ANTISNATCH_SOS]", ignoreCase = true)) {
                Log.e(TAG, "🚨 EMERGENCY SOS RECEIVED FROM $sender: $body")
                triggerVigorousEmergencyAlert(context, sender, body)
                continue
            }

            // 2. Detect remote SMS commands
            val cleanBody = body.trim()
            val commandRegex = Regex("""!antisnatch(\s+unlock)?\s+(\d{4,8})""", RegexOption.IGNORE_CASE)
            val match = commandRegex.find(cleanBody)
            if (match != null) {
                val isUnlockCommand = match.groupValues[1].isNotBlank()
                val enteredCode = match.groupValues[2].trim()

                val isValidCode = Config.verifyRemoteCode(context, enteredCode) || Config.verifyPin(context, enteredCode)
                val trustedNumbers = Config.getTrustedNumbers(context)
                val isSenderTrusted = trustedNumbers.isEmpty() || Config.isTrusted(context, sender)

                if (isSenderTrusted && isValidCode) {
                    if (isUnlockCommand) {
                        Log.w(TAG, "🔓 Valid Remote Unlock Command Received from $sender!")
                        DecoyActivity.instance?.finish()
                        context.startService(
                            Intent(context, CheckInService::class.java)
                                .setAction(CheckInService.ACTION_STOP)
                                .putExtra(CheckInService.EXTRA_AUTHORIZED, true)
                        )
                    } else {
                        Log.w(TAG, "🚨 Valid Remote Panic Trigger Command Received from $sender!")
                        startPanic(context, "remote_command")
                    }
                } else {
                    Log.w(TAG, "Remote command rejected. SenderTrusted: $isSenderTrusted, ValidCode: $isValidCode")
                }
            }
        }
    }

    private fun triggerVigorousEmergencyAlert(context: Context, sender: String, message: String) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "vigorous_emergency_sos_channel"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            // Intense repeating vibration pattern
            val vigorousVibrationPattern = longArrayOf(0, 1000, 200, 1000, 200, 1000, 200, 1500)
            val channel = NotificationChannel(
                channelId,
                "CRITICAL EMERGENCY SOS ALERTS",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Vigorous high-priority emergency SOS alerts from Anti-Snatch contacts"
                enableLights(true)
                lightColor = android.graphics.Color.RED
                enableVibration(true)
                setVibrationPattern(vigorousVibrationPattern)
                setSound(soundUri, audioAttributes)
                setBypassDnd(true) // Bypass Do Not Disturb mode
            }
            notificationManager.createNotificationChannel(channel)
        }

        // Open Google Maps location if link exists in message
        val mapUriMatch = Regex("""https://maps\.google\.com/\?q=[-?\d.,]+""").find(message)?.value
        val mapIntent = if (mapUriMatch != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse(mapUriMatch)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        } else {
            Intent(context, com.example.comqydeantisnatch.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, mapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("🚨 CRITICAL SOS FROM $sender!")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOngoing(true)
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setContentIntent(pendingIntent)
            .addAction(
                android.R.drawable.ic_menu_mapmode,
                "OPEN LOCATION MAP",
                pendingIntent
            )
            .build()

        notificationManager.notify(9999, notification)
    }

    private fun handleSim(context: Context, intent: Intent) {
        if (!Config.isArmed(context)) return
        val state = intent.getIntExtra(EXTRA_SIM_STATE, -1)
        if (state == TelephonyManager.SIM_STATE_ABSENT) {
            Log.w(TAG, "SIM card removed!")
            startPanic(context, "sim_removed")
        } else if (state == TelephonyManager.SIM_STATE_READY) {
            try {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                val simNumber = tm?.line1Number?.takeIf { it.isNotBlank() } ?: "New SIM Detected"
                Log.w(TAG, "SIM card active/changed. Current SIM Number: $simNumber")
            } catch (_: Exception) {}
        }
    }

    private fun handlePowerDisconnected(context: Context) {
        if ((Config.isArmed(context) || Config.isChargerGuardEnabled(context)) && Config.hasPin(context)) {
            Log.w(TAG, "CHARGER UNPLUGGED! Triggering emergency decoy and panic mode.")
            startPanic(context, "charger_unplugged")
        }
    }

    private fun maskMpesaBalance(body: String, fakeLimit: String): String {
        val balanceRegex = Regex("""(balance is|Account balance:?\s*)Ksh\s*[\d,]+(\.\d{2})?""", RegexOption.IGNORE_CASE)
        return balanceRegex.replace(body) { match ->
            val prefix = match.groupValues[1]
            "$prefix Ksh $fakeLimit.00"
        }
    }

    private fun showMaskedMpesaNotification(context: Context, sender: String, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "mpesa_masked_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "M-PESA Messages", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("M-PESA")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % 10000).toInt(), notification)
    }

    private fun startPanic(context: Context, reason: String) {
        val i = Intent(context, CheckInService::class.java)
            .setAction(CheckInService.ACTION_PANIC)
            .putExtra(CheckInService.EXTRA_REASON, reason)
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
    }
}
