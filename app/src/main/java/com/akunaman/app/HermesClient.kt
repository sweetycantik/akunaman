package com.akunaman.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Klien API OpenAI-compatible — dipakai untuk Hermes dan model
 * API lain yang formatnya sama (/v1/chat/completions).
 *
 * Prinsip keamanan:
 * - Hanya https ke host PUBLIK (lihat UrlSafety): baseUrl yang diisi
 *   pengguna ditolak bila mengarah ke localhost, alamat privat
 *   (RFC 1918), link-local, atau endpoint metadata cloud — dicek saat
 *   disimpan (Stores.addApiParticipant) dan di sini sebelum request
 *   (termasuk resolve DNS). Ini menutup SSRF VULN-0001 (Strix).
 * - API key hanya dikirim sebagai header Authorization ke host itu,
 *   tidak pernah ditulis ke log, tidak pernah disimpan di chat history.
 * - Tidak ada auto-retry yang mengulang kirim tanpa batas (maks 1x).
 * - Timeout 60 detik.
 *
 * Catatan jujur: Muse TIDAK punya API resmi, jadi Muse tidak bisa
 * dipanggil lewat klien ini. Muse hanya bisa ikut grup lewat relay
 * manual di WebView (lihat GroupChatActivity + WebActivity).
 */
object HermesClient {

    data class ApiResult(val ok: Boolean, val text: String)

    /**
     * Fungsi BLOCKING: panggil dari thread latar (bukan UI thread).
     * Sengaja tanpa coroutine supaya aplikasi ini tidak butuh
     * library kotlinx-coroutines (framework-only).
     */
    fun chat(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): ApiResult {
        // Pertahanan kedua (VULN-0001): validasi ulang lengkap termasuk
        // DNS sebelum request. Fungsi ini jalan di thread latar (lihat
        // pemanggil di GroupChatActivity), jadi resolve DNS aman di sini.
        // Menangkap hostname yang resolve ke IP privat — yang lolos dari
        // cek simpan (cek simpan tanpa DNS supaya aman di UI thread).
        UrlSafety.validateApiBaseUrlWithDns(baseUrl).onFailure { e ->
            return ApiResult(false, e.message ?: "Base URL API tidak diizinkan.")
        }
        return runCatching {
            val url = URL("$baseUrl/chat/completions")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 60_000
                readTimeout = 60_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
                doOutput = true
            }

            val messages = JSONArray()
            if (systemPrompt.isNotBlank()) {
                messages.put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
            }
            // Riwayat grup 50 pesan terakhir, sebagai konteks.
            history.takeLast(50).forEach { m ->
                messages.put(JSONObject().apply {
                    put("role", if (m.senderId == "user") "user" else "assistant")
                    put("content", "[${m.sender}] ${m.text}")
                })
            }
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })

            val body = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("temperature", 0.7)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            conn.disconnect()

            if (code !in 200..299) {
                ApiResult(false, "API gagal (HTTP $code). Cek base URL / model / key. Pesan server dipotong demi keamanan.")
            } else {
                val content = JSONObject(text)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content", "")
                    ?.trim()
                    .orEmpty()
                if (content.isEmpty()) ApiResult(false, "API menjawab kosong.")
                else ApiResult(true, content)
            }
        }.getOrElse { e ->
            ApiResult(false, "Tidak bisa menghubungi API: ${e.message ?: "error jaringan"}")
        }
    }
}
