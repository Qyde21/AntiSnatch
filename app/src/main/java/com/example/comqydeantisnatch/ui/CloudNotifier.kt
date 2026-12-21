package com.example.comqydeantisnatch.ui

import android.content.Context
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object CloudNotifier {
    private const val TAG = "CloudNotifier"

    fun notifyAll(context: Context, message: String, photoFile: File? = null) {
        val tgToken = Config.getTelegramToken(context)
        val tgChatId = Config.getTelegramChatId(context)
        val discordUrl = Config.getDiscordWebhook(context)

        if (tgToken.isNotBlank() && tgChatId.isNotBlank()) {
            Thread { sendTelegram(tgToken, tgChatId, message, photoFile) }.start()
        }

        if (discordUrl.isNotBlank()) {
            Thread { sendDiscord(discordUrl, message, photoFile) }.start()
        }
    }

    private fun sendTelegram(token: String, chatId: String, message: String, photoFile: File?) {
        try {
            if (photoFile != null && photoFile.exists()) {
                // Send photo with caption
                val boundary = "*****" + System.currentTimeMillis() + "*****"
                val twoHyphens = "--"
                val lineEnd = "\r\n"
                val url = URL("https://api.telegram.org/bot$token/sendPhoto")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

                val dos = java.io.DataOutputStream(conn.outputStream)
                dos.writeBytes(twoHyphens + boundary + lineEnd)
                dos.writeBytes("Content-Disposition: form-data; name=\"chat_id\"$lineEnd$lineEnd$chatId$lineEnd")

                dos.writeBytes(twoHyphens + boundary + lineEnd)
                dos.writeBytes("Content-Disposition: form-data; name=\"caption\"$lineEnd$lineEnd$message$lineEnd")

                dos.writeBytes(twoHyphens + boundary + lineEnd)
                dos.writeBytes("Content-Disposition: form-data; name=\"photo\"; filename=\"${photoFile.name}\"$lineEnd")
                dos.writeBytes("Content-Type: image/jpeg$lineEnd$lineEnd")

                photoFile.inputStream().use { input ->
                    val buffer = ByteArray(4096)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        dos.write(buffer, 0, bytesRead)
                    }
                }
                dos.writeBytes(lineEnd)
                dos.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd)
                dos.flush()
                dos.close()

                Log.i(TAG, "Telegram photo alert response: ${conn.responseCode}")
            } else {
                // Send text message
                val url = URL("https://api.telegram.org/bot$token/sendMessage")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val payload = "{\"chat_id\": \"$chatId\", \"text\": \"$message\"}"
                conn.outputStream.write(payload.toByteArray())
                Log.i(TAG, "Telegram text alert response: ${conn.responseCode}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Telegram notification error", e)
        }
    }

    private fun sendDiscord(webhookUrl: String, message: String, photoFile: File?) {
        try {
            val url = URL(webhookUrl)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            val escapedMsg = message.replace("\"", "\\\"").replace("\n", "\\n")
            val payload = "{\"content\": \"$escapedMsg\"}"
            conn.outputStream.write(payload.toByteArray())
            Log.i(TAG, "Discord webhook response: ${conn.responseCode}")
        } catch (e: Exception) {
            Log.e(TAG, "Discord notification error", e)
        }
    }
}
