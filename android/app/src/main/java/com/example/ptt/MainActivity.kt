package com.example.ptt

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.ptt.network.TokenClient
import com.example.ptt.ptt.ConnectionState
import com.example.ptt.ptt.PttForegroundService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var hardwareKeyActive = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions evaluated on connect */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestRequiredPermissions()

        setContent {
            PttScreen(
                onJoin = { room, user -> joinChannel(room, user) },
                onLeave = { PttForegroundService.leave(this) },
                onTalkChange = { talking -> PttForegroundService.setTalk(this, talking) }
            )
        }
    }

    private fun requestRequiredPermissions() {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.RECORD_AUDIO)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isPttKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_BUTTON_B ||
            event.keyCode == 261

        if (isPttKey && PttForegroundService.connectionState.value == ConnectionState.CONNECTED) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (!hardwareKeyActive) {
                        hardwareKeyActive = true
                        PttForegroundService.setTalk(this, true)
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    if (hardwareKeyActive) {
                        hardwareKeyActive = false
                        PttForegroundService.setTalk(this, false)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun joinChannel(roomName: String, identity: String) {
        requestRequiredPermissions()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) return

        lifecycleScope.launch {
            try {
                val creds = TokenClient.fetchCredentials(roomName, identity)
                PttForegroundService.join(this@MainActivity, creds.url, creds.token, roomName)
            } catch (e: Exception) {
                android.widget.Toast.makeText(
                    this@MainActivity,
                    "Error: ${e.message}",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}

@Composable
private fun PttScreen(
    onJoin: (room: String, user: String) -> Unit,
    onLeave: () -> Unit,
    onTalkChange: (Boolean) -> Unit
) {
    val connState by PttForegroundService.connectionState.collectAsStateWithLifecycle()
    val isTransmitting by PttForegroundService.isTransmitting.collectAsStateWithLifecycle()
    val activeSpeakers by PttForegroundService.activeSpeakers.collectAsStateWithLifecycle()
    val errorMsg by PttForegroundService.errorMessage.collectAsStateWithLifecycle()

    var roomInput by remember { mutableStateOf("ops-channel-1") }
    var userInput by remember { mutableStateOf("user-${(100..999).random()}") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Full-Duplex PTT", style = MaterialTheme.typography.headlineSmall)
            Text("Status: ${connState.name}", style = MaterialTheme.typography.bodyMedium)

            if (connState == ConnectionState.DISCONNECTED) {
                OutlinedTextField(
                    value = roomInput,
                    onValueChange = { roomInput = it },
                    label = { Text("Channel / Room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    label = { Text("Your Callsign / ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onJoin(roomInput.trim(), userInput.trim()) },
                    enabled = roomInput.isNotBlank() && userInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Connect Channel")
                }
            } else {
                OutlinedButton(
                    onClick = onLeave,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disconnect")
                }
            }

            if (activeSpeakers.isNotEmpty()) {
                Text(
                    text = "Speaking now: ${activeSpeakers.joinToString(", ")}",
                    color = Color(0xFF2E7D32),
                    fontWeight = FontWeight.SemiBold
                )
            }

            errorMsg?.let {
                Text(text = it, color = MaterialTheme.colorScheme.error)
            }
        }

        val buttonColor = when {
            connState != ConnectionState.CONNECTED -> Color.Gray
            isTransmitting -> Color(0xFFD32F2F)
            else -> Color(0xFF1565C0)
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(200.dp)
                .clip(CircleShape)
                .background(buttonColor)
                .pointerInput(connState) {
                    if (connState != ConnectionState.CONNECTED) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onTalkChange(true)
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            onTalkChange(false)
                        }
                    }
                }
        ) {
            Text(
                text = when {
                    connState != ConnectionState.CONNECTED -> "OFFLINE"
                    isTransmitting -> "TALKING"
                    else -> "HOLD TO TALK"
                },
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = "Tip: Hold Volume Down to talk when quick-toggling",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
