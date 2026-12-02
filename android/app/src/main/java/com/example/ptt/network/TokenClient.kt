package com.example.ptt.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class SessionCredentials(
    val url: String,
    val token: String
)

object TokenClient {
    // Replace with your deployed server URL (10.0.2.2 reaches host localhost from Android emulator)
    private const val TOKEN_ENDPOINT = "http://10.0.2.2:8080/token"

    suspend fun fetchCredentials(roomName: String, identity: String): SessionCredentials =
        withContext(Dispatchers.IO) {
            val conn = (URL(TOKEN_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
            }

            val payload = JSONObject()
                .put("roomName", roomName)
                .put("identity", identity)
                .toString()

            OutputStreamWriter(conn.outputStream).use { writer ->
                writer.write(payload)
                writer.flush()
            }

            if (conn.responseCode !in 200..299) {
                error("Token server returned HTTP ${conn.responseCode}")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            SessionCredentials(
                url = json.getString("url"),
                token = json.getString("token")
            )
        }
}
