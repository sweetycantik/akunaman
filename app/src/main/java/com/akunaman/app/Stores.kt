package com.akunaman.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Penyimpanan lokal saja.
 *
 * Batas yang disengaja (keamanan, bukan kekurangan):
 * - Maks 5 profil Muse. Ini untuk akun pribadi pengguna sendiri,
 *   bukan untuk farming / memutar kuota antar banyak akun.
 * - Tidak ada impor/ekspor cookie, tidak ada baca cookie.
 * - API key hanya untuk peserta API dan disimpan terenkripsi.
 */
object Stores {
    const val MAX_PROFILES = 5

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("akunaman", Context.MODE_PRIVATE)

    // ---------- Profil Muse ----------

    fun listProfiles(ctx: Context): List<Profile> {
        val raw = prefs(ctx).getString("profiles", "[]") ?: "[]"
        return runCatching { JSONArray(raw).toList { Profile.fromJson(it) } }.getOrDefault(emptyList())
    }

    fun addProfile(ctx: Context, name: String): Result<Profile> {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Nama akun tidak boleh kosong"))
        val list = listProfiles(ctx).toMutableList()
        if (list.size >= MAX_PROFILES) {
            return Result.failure(IllegalStateException("Maksimal $MAX_PROFILES akun Muse di versi ini"))
        }
        val p = Profile(UUID.randomUUID().toString(), clean, System.currentTimeMillis())
        list.add(p)
        saveProfiles(ctx, list)
        return Result.success(p)
    }

    fun renameProfile(ctx: Context, id: String, newName: String): Boolean {
        val clean = newName.trim().take(40)
        if (clean.isEmpty()) return false
        val list = listProfiles(ctx).map { if (it.id == id) it.copy(name = clean) else it }
        saveProfiles(ctx, list)
        return true
    }

    fun deleteProfile(ctx: Context, id: String) {
        val profile = listProfiles(ctx).find { it.id == id } ?: return
        saveProfiles(ctx, listProfiles(ctx).filter { it.id != id })
        deleteProfileWebData(ctx, profile)
        // Hapus juga pesan grup yang merujuk profil ini? Tidak — riwayat
        // grup dibiarkan, hanya keanggotaan grup yang dibersihkan di GroupStore.
        val groups = listGroups(ctx).map { g ->
            g.copy(memberIds = g.memberIds.filter { it != "muse:$id" })
        }
        saveGroups(ctx, groups)
    }

    private fun saveProfiles(ctx: Context, list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("profiles", arr.toString()).apply()
    }

    /**
     * Hapus data login WebView untuk SATU profil saja, berdasarkan suffix-nya.
     * Dipanggil saat profil dihapus, atau dari tombol "Hapus data login"
     * di MainActivity. Jangan panggil saat proses :webview sedang jalan
     * untuk profil itu — tutup WebActivity dulu.
     */
    fun deleteProfileWebData(ctx: Context, profile: Profile) {
        runCatching {
            val parent = ctx.filesDir.parentFile ?: return@runCatching
            val dir = File(parent, "app_webview_${profile.webViewSuffix()}")
            if (dir.exists()) dir.deleteRecursively()
            val cache = File(ctx.cacheDir, "webview_${profile.webViewSuffix()}")
            if (cache.exists()) cache.deleteRecursively()
        }
    }

    // ---------- Peserta API (mis. Hermes) ----------

    fun listApiParticipants(ctx: Context): List<ApiParticipant> {
        val raw = prefs(ctx).getString("api_participants", "[]") ?: "[]"
        return runCatching { JSONArray(raw).toList { ApiParticipant.fromJson(it) } }
            .getOrDefault(emptyList())
    }

    fun addApiParticipant(ctx: Context, name: String, baseUrl: String, model: String, apiKey: String): Result<ApiParticipant> {
        val n = name.trim().take(40)
        val url = baseUrl.trim().trimEnd('/')
        val m = model.trim().take(120)
        if (n.isEmpty() || url.isEmpty() || m.isEmpty() || apiKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Nama, URL, model, dan API key wajib diisi"))
        }
        // VULN-0001 (SSRF): validasi base URL sebelum disimpan — wajib https,
        // tolak localhost / alamat privat / link-local / metadata cloud.
        // Tanpa DNS di sini (UI thread); cek DNS lengkap di HermesClient.chat().
        UrlSafety.validateApiBaseUrl(url).onFailure { return Result.failure(it) }
        val p = ApiParticipant(UUID.randomUUID().toString(), n, url, m)
        val list = listApiParticipants(ctx).toMutableList()
        list.add(p)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("api_participants", arr.toString()).apply()
        saveApiKey(ctx, p.id, apiKey.trim())
        return Result.success(p)
    }

    fun deleteApiParticipant(ctx: Context, id: String) {
        saveApiParticipants(ctx, listApiParticipants(ctx).filter { it.id != id })
        SecretStore.delete(ctx, id)
        val groups = listGroups(ctx).map { g ->
            g.copy(memberIds = g.memberIds.filter { it != "api:$id" })
        }
        saveGroups(ctx, groups)
    }

    private fun saveApiParticipants(ctx: Context, list: List<ApiParticipant>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("api_participants", arr.toString()).apply()
    }

    /**
     * Penyimpanan API key terenkripsi, framework-only (tanpa library).
     * Kunci AES-256 dibuat & disimpan di AndroidKeyStore (tidak bisa
     * diekstrak dari HP), enkripsi AES/GCM. Yang disimpan di
     * SharedPreferences hanya IV + ciphertext (Base64), bukan key asli.
     */
    object SecretStore {
        private const val ALIAS = "akunaman_api_key"
        private const val PREFS = "akunaman_secrets"

        private fun getOrCreateKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            return kg.generateKey()
        }

        fun save(ctx: Context, id: String, value: String): Boolean = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val stored = Base64.encodeToString(iv, Base64.NO_WRAP) + "." +
                Base64.encodeToString(ct, Base64.NO_WRAP)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("key_$id", stored).apply()
            true
        }.getOrDefault(false)

        fun load(ctx: Context, id: String): String? = runCatching {
            val stored = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("key_$id", null) ?: return null
            val parts = stored.split(".")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()

        fun delete(ctx: Context, id: String) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove("key_$id").apply()
        }
    }

    fun saveApiKey(ctx: Context, apiId: String, key: String) {
        SecretStore.save(ctx, apiId, key)
    }

    fun getApiKey(ctx: Context, apiId: String): String? = SecretStore.load(ctx, apiId)

    // ---------- Grup ----------

    fun listGroups(ctx: Context): List<Group> {
        val raw = prefs(ctx).getString("groups", "[]") ?: "[]"
        return runCatching { JSONArray(raw).toList { Group.fromJson(it) } }.getOrDefault(emptyList())
    }

    fun addGroup(ctx: Context, name: String, mode: GroupMode, memberIds: List<String>): Result<Group> {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Nama grup tidak boleh kosong"))
        if (memberIds.size < 2) return Result.failure(IllegalArgumentException("Grup butuh minimal 2 peserta"))
        val g = Group(UUID.randomUUID().toString(), clean, mode, memberIds.distinct(), System.currentTimeMillis())
        saveGroups(ctx, listGroups(ctx) + g)
        return Result.success(g)
    }

    fun deleteGroup(ctx: Context, id: String) {
        saveGroups(ctx, listGroups(ctx).filter { it.id != id })
        // Hapus riwayat chat grup itu juga.
        prefs(ctx).edit().remove("messages_$id").apply()
    }

    /** Tetapkan / hapus (null) admin grup. Admin harus salah satu member grup. */
    fun setGroupAdmin(ctx: Context, groupId: String, adminId: String?): Boolean {
        val groups = listGroups(ctx)
        val g = groups.find { it.id == groupId } ?: return false
        if (adminId != null && adminId !in g.memberIds) return false
        saveGroups(ctx, groups.map { if (it.id == groupId) it.copy(adminId = adminId) else it })
        return true
    }

    /** Nyalakan / matikan Auto-Kirim untuk satu grup. */
    fun setGroupAutoSend(ctx: Context, groupId: String, on: Boolean): Boolean {
        val groups = listGroups(ctx)
        if (groups.none { it.id == groupId }) return false
        saveGroups(ctx, groups.map { if (it.id == groupId) it.copy(autoSend = on) else it })
        return true
    }

    private fun saveGroups(ctx: Context, list: List<Group>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("groups", arr.toString()).apply()
    }

    // ---------- Pesan grup (lokal, maks 200 terakhir per grup) ----------

    fun listMessages(ctx: Context, groupId: String): List<ChatMessage> {
        val raw = prefs(ctx).getString("messages_$groupId", "[]") ?: "[]"
        return runCatching { JSONArray(raw).toList { ChatMessage.fromJson(it) } }
            .getOrDefault(emptyList())
    }

    fun addMessage(ctx: Context, msg: ChatMessage) {
        val list = (listMessages(ctx, msg.groupId) + msg).takeLast(200)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("messages_${msg.groupId}", arr.toString()).apply()
    }

    fun markMuseReplyDone(ctx: Context, messageId: String, groupId: String, replyText: String) {
        val list = listMessages(ctx, groupId).map {
            if (it.id == messageId) it.copy(text = replyText, pendingMuseReply = false) else it
        }
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("messages_$groupId", arr.toString()).apply()
    }

    /** Ubah teks pesan tanpa mengubah status pending-nya (untuk status Auto-Kirim). */
    fun updateMessageText(ctx: Context, groupId: String, messageId: String, newText: String) {
        val list = listMessages(ctx, groupId).map {
            if (it.id == messageId) it.copy(text = newText) else it
        }
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("messages_$groupId", arr.toString()).apply()
    }

    // ---------- Like / Ack (siapa yang paham & mengerjakan perintah) ----------

    fun listAcks(ctx: Context, groupId: String): List<Ack> {
        val raw = prefs(ctx).getString("acks_$groupId", "[]") ?: "[]"
        return runCatching { JSONArray(raw).toList { Ack.fromJson(it) } }.getOrDefault(emptyList())
    }

    fun acksForMessage(ctx: Context, groupId: String, messageId: String): List<Ack> =
        listAcks(ctx, groupId).filter { it.messageId == messageId }

    /** Simpan / perbarui ack satu peserta untuk satu perintah. */
    fun setAck(ctx: Context, groupId: String, ack: Ack) {
        val updated = (listAcks(ctx, groupId).filterNot {
            it.messageId == ack.messageId && it.senderId == ack.senderId
        } + ack).takeLast(500)
        val arr = JSONArray()
        updated.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("acks_$groupId", arr.toString()).apply()
    }

    // ---------- Status giliran Auto-Kirim (pemulihan kalau aplikasi tertutup) ----------

    /**
     * Simpan peta giliran Auto-Kirim yang sedang berjalan (satu JSON per
     * grup) supaya kalau aplikasi sempat tertutup/dibunuh sistem saat
     * WebView masih bekerja, giliran itu bisa dipulihkan saat aplikasi
     * dibuka lagi: jawaban yang sudah ada tetap masuk grup, yang
     * terhenti dilaporkan gagal (bisa kirim manual).
     */
    fun saveAutoRun(ctx: Context, groupId: String, runJson: JSONObject) {
        prefs(ctx).edit().putString("autorun_$groupId", runJson.toString()).apply()
    }

    fun loadAutoRun(ctx: Context, groupId: String): JSONObject? {
        val raw = prefs(ctx).getString("autorun_$groupId", null) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    fun clearAutoRun(ctx: Context, groupId: String) {
        prefs(ctx).edit().remove("autorun_$groupId").apply()
    }

    /** Helper JSON: konteks grup (50 pesan terakhir, selaras dengan relay). */
    fun messagesToJsonForApi(messages: List<ChatMessage>): JSONArray {
        val arr = JSONArray()
        messages.takeLast(50).forEach {
            arr.put(JSONObject().apply {
                put("sender", it.sender)
                put("text", it.text)
            })
        }
        return arr
    }
}
