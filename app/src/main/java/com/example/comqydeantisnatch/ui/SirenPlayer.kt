package com.example.comqydeantisnatch.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.util.Log

object SirenPlayer {
    private const val TAG = "SirenPlayer"
    private var mediaPlayer: MediaPlayer? = null

    fun startSiren(context: Context) {
        try {
            stopSiren()
            val alertUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            mediaPlayer = MediaPlayer().apply {
                setDataSource(context, alertUri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                setVolume(1.0f, 1.0f)
                prepare()
                start()
            }
            Log.i(TAG, "🚨 Loud Police Siren started playing!")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play siren", e)
        }
    }

    fun stopSiren() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
            mediaPlayer = null
            Log.i(TAG, "🛑 Siren stopped.")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping siren", e)
        }
    }
}
