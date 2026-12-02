package com.example.ptt.ptt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED }

class PttForegroundService : LifecycleService() {

    private var room: Room? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        const val ACTION_JOIN = "com.example.ptt.action.JOIN"
        const val ACTION_SET_TALK = "com.example.ptt.action.SET_TALK"
        const val ACTION_LEAVE = "com.example.ptt.action.LEAVE"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_TOKEN = "extra_token"
        const val EXTRA_ROOM = "extra_room"
        const val EXTRA_TALK = "extra_talk"

        private const val CHANNEL_ID = "ptt_full_duplex_channel"
        private const val NOTIFICATION_ID = 4001

        private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
        val connectionState: StateFlow<ConnectionState> = _connectionState

        private val _isTransmitting = MutableStateFlow(false)
        val isTransmitting: StateFlow<Boolean> = _isTransmitting

        private val _activeSpeakers = MutableStateFlow<List<String>>(emptyList())
        val activeSpeakers: StateFlow<List<String>> = _activeSpeakers

        private val _currentRoom = MutableStateFlow("")
        val currentRoom: StateFlow<String> = _currentRoom

        private val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage

        fun join(context: Context, url: String, token: String, roomName: String) {
            val intent = Intent(context, PttForegroundService::class.java).apply {
                action = ACTION_JOIN
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TOKEN, token)
                putExtra(EXTRA_ROOM, roomName)
            }
            context.startForegroundService(intent)
        }

        fun setTalk(context: Context, talking: Boolean) {
            if (_connectionState.value != ConnectionState.CONNECTED) return
            val intent = Intent(context, PttForegroundService::class.java).apply {
                action = ACTION_SET_TALK
                putExtra(EXTRA_TALK, talking)
            }
            context.startService(intent)
        }

        fun leave(context: Context) {
            val intent = Intent(context, PttForegroundService::class.java).apply {
                action = ACTION_LEAVE
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_JOIN -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
                val roomName = intent.getStringExtra(EXTRA_ROOM).orEmpty()
                _currentRoom.value = roomName
                startForeground(NOTIFICATION_ID, buildNotification("Connecting to $roomName..."))
                connectRoom(url, token, roomName)
            }
            ACTION_SET_TALK -> {
                val talking = intent.getBooleanExtra(EXTRA_TALK, false)
                updateTalkState(talking)
            }
            ACTION_LEAVE -> {
                disconnectAndStop()
            }
        }
        return START_NOT_STICKY
    }

    private fun connectRoom(url: String, token: String, roomName: String) {
        _connectionState.value = ConnectionState.CONNECTING
        _errorMessage.value = null

        serviceScope.launch {
            try {
                room?.release()
                val newRoom = LiveKit.create(applicationContext)
                room = newRoom

                launch {
                    newRoom.events.collect { event ->
                        when (event) {
                            is RoomEvent.ActiveSpeakersChanged -> {
                                _activeSpeakers.value = event.speakers.map {
                                    it.name ?: it.identity?.value ?: "Speaker"
                                }
                            }
                            is RoomEvent.Disconnected -> {
                                _isTransmitting.value = false
                                _activeSpeakers.value = emptyList()
                                _connectionState.value = ConnectionState.DISCONNECTED
                            }
                            else -> Unit
                        }
                    }
                }

                newRoom.connect(url, token)
                // Keep full-duplex session warm, muted until PTT is held
                newRoom.localParticipant.setMicrophoneEnabled(false)
                _connectionState.value = ConnectionState.CONNECTED
                updateNotification("Live on #$roomName (Hold PTT to speak)")
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Failed to connect"
                disconnectAndStop()
            }
        }
    }

    private fun updateTalkState(talking: Boolean) {
        if (_connectionState.value != ConnectionState.CONNECTED) return
        _isTransmitting.value = talking
        serviceScope.launch {
            try {
                room?.localParticipant?.setMicrophoneEnabled(talking)
                updateNotification(
                    if (talking) "Transmitting on #${_currentRoom.value}..."
                    else "Live on #${_currentRoom.value} (Hold PTT to speak)"
                )
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Mic toggle failed"
            }
        }
    }

    private fun disconnectAndStop() {
        _isTransmitting.value = false
        _activeSpeakers.value = emptyList()
        _connectionState.value = ConnectionState.DISCONNECTED
        room?.disconnect()
        room?.release()
        room = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Full-Duplex PTT Session",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val leaveIntent = Intent(this, PttForegroundService::class.java).apply {
            action = ACTION_LEAVE
        }
        val leavePendingIntent = PendingIntent.getService(
            this,
            0,
            leaveIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Walkie-Talkie")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Leave", leavePendingIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
        serviceScope.cancel()
        room?.release()
        super.onDestroy()
    }
}
