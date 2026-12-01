package com.akunaman.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Model data lokal. Semua tersimpan di HP saja, tidak ada server.
 * Tidak ada password, cookie, atau token Muse yang disimpan di sini.
 * Satu-satunya kredensial yang disimpan adalah API key untuk
 * peserta API (mis. Hermes via OpenAI-compatible API), dan itu
 * disimpan terpisah dan terenkripsi lewat AndroidKeyStore (lihat Stores.SecretStore).
 */

data class Profile(
    val id: String,
    val name: String,
    val createdAt: Long
) {
    /** Suffix WebView: hanya huruf/angka, maks 12 karakter. */
    fun webViewSuffix(): String = "p" + id.replace("-", "").take(11)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            id = o.getString("id"),
            name = o.getString("name"),
            createdAt = o.optLong("createdAt", 0L)
        )
    }
}

data class ApiParticipant(
    val id: String,
    val name: String,       // mis. "Hermes"
    val baseUrl: String,    // mis. "https://api.contoh.com/v1" — diisi pengguna, tanpa trailing slash
    val model: String       // mis. "hermes-3-llama-3.1-8b" — diisi pengguna
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("baseUrl", baseUrl)
        put("model", model)
    }

    companion object {
        fun fromJson(o: JSONObject) = ApiParticipant(
            id = o.getString("id"),
            name = o.getString("name"),
            baseUrl = o.getString("baseUrl"),
            model = o.getString("model")
        )
    }
}

enum class GroupMode { PARALLEL, REVIEW, RELAY }

data class Group(
    val id: String,
    val name: String,
    val mode: GroupMode,
    /** ID peserta, diawali "muse:" untuk profil Muse atau "api:" untuk peserta API. */
    val memberIds: List<String>,
    val createdAt: Long,
    /**
     * ID peserta yang dijadikan ADMIN grup (nullable = belum diatur).
     * Admin adalah 1 orang (1 akun Muse atau 1 peserta API) yang
     * mendengarkan perintah PRESIDENT (pemilik grup = pengguna) duluan:
     * di mode REVIEW/RELAY rantai dimulai dari admin, dan di semua mode
     * perintah yang sampai ke admin diberi penanda peran admin.
     */
    val adminId: String? = null,
    /**
     * Auto-Kirim (default ON, sesuai permintaan pengguna): tiap perintah
     * President dikirim OTOMATIS ke chat utama tiap akun Muse (satu per
     * satu, lewat WebView profil itu), jawabannya dibawa kembali ke grup.
     * Kalau OFF, kembali ke relay manual (buka Muse, kirim sendiri,
     * tempel jawaban). Bisa diubah per grup dari layar grup.
     */
    val autoSend: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("mode", mode.name)
        put("memberIds", JSONArray(memberIds))
        put("createdAt", createdAt)
        if (adminId != null) put("adminId", adminId)
        put("autoSend", autoSend)
    }

    companion object {
        fun fromJson(o: JSONObject): Group {
            val arr = o.optJSONArray("memberIds") ?: JSONArray()
            val members = mutableListOf<String>()
            for (i in 0 until arr.length()) members.add(arr.getString(i))
            return Group(
                id = o.getString("id"),
                name = o.getString("name"),
                mode = runCatching { GroupMode.valueOf(o.optString("mode", "PARALLEL")) }
                    .getOrDefault(GroupMode.PARALLEL),
                memberIds = members,
                createdAt = o.optLong("createdAt", 0L),
                adminId = o.optString("adminId", "").ifEmpty { null },
                autoSend = o.optBoolean("autoSend", true)
            )
        }
    }
}

data class ChatMessage(
    val id: String,
    val groupId: String,
    val sender: String,     // "President (Kamu)" atau nama peserta
    val senderId: String,   // "user", "muse:<id>", "api:<id>"
    val text: String,
    val timestamp: Long,
    /** Untuk peserta Muse: "menunggu" sampai pengguna menempel jawabannya. */
    val pendingMuseReply: Boolean = false,
    /**
     * ID pesan perintah yang dijawab pesan ini (untuk pesan jawaban /
     * pesan "menunggu" dari peserta). Dipakai fitur Like/Ack supaya
     * tanda "paham & mengerjakan" nempel di pesan perintah President.
     */
    val replyToId: String? = null,
    /**
     * Perintah relay LENGKAP untuk peserta Muse ini (konteks + perintah).
     * Disimpan di sini supaya isi pesan di grup bisa SINGKAT (tanpa
     * pengulangan perintah), sementara teks lengkapnya tetap tersedia
     * untuk dikirim — otomatis (Auto-Kirim) atau manual (Buka Muse).
     * Tidak pernah ditampilkan di daftar pesan grup.
     */
    val relayText: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("groupId", groupId)
        put("sender", sender)
        put("senderId", senderId)
        put("text", text)
        put("timestamp", timestamp)
        put("pendingMuseReply", pendingMuseReply)
        if (replyToId != null) put("replyToId", replyToId)
        if (relayText != null) put("relayText", relayText)
    }

    companion object {
        fun fromJson(o: JSONObject) = ChatMessage(
            id = o.getString("id"),
            groupId = o.getString("groupId"),
            sender = o.getString("sender"),
            senderId = o.getString("senderId"),
            text = o.getString("text"),
            timestamp = o.optLong("timestamp", 0L),
            pendingMuseReply = o.optBoolean("pendingMuseReply", false),
            replyToId = o.optString("replyToId", "").ifEmpty { null },
            relayText = o.optString("relayText", "").ifEmpty { null }
        )
    }
}

/**
 * Tanda "Like" / pengakuan peserta atas satu perintah President.
 * Mirip daftar "siapa saja yang likes": semua orang di grup bisa
 * melihat siapa yang sudah paham & mengerjakan, dan siapa yang belum.
 *
 * WORKING = peserta sudah membaca perintah, paham, dan sedang
 *           mengerjakan (untuk Muse: ditandai manual oleh pengguna
 *           setelah melihat Muse mulai bekerja; untuk peserta API:
 *           ditandai otomatis saat panggilan API dimulai).
 * DONE    = peserta sudah selesai menjawab perintah itu.
 */
enum class AckStatus { WORKING, DONE }

data class Ack(
    val messageId: String,   // ID pesan perintah President yang diakui
    val senderId: String,    // "muse:<id>" atau "api:<id>"
    val senderName: String,
    val status: AckStatus,
    val timestamp: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("messageId", messageId)
        put("senderId", senderId)
        put("senderName", senderName)
        put("status", status.name)
        put("timestamp", timestamp)
    }

    companion object {
        fun fromJson(o: JSONObject) = Ack(
            messageId = o.getString("messageId"),
            senderId = o.getString("senderId"),
            senderName = o.getString("senderName"),
            status = runCatching { AckStatus.valueOf(o.optString("status", "WORKING")) }
                .getOrDefault(AckStatus.WORKING),
            timestamp = o.optLong("timestamp", 0L)
        )
    }
}

fun <T> JSONArray.toList(mapper: (JSONObject) -> T): List<T> {
    val out = mutableListOf<T>()
    for (i in 0 until length()) out.add(mapper(getJSONObject(i)))
    return out
}
