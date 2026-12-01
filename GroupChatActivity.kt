package com.akunaman.app

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Group Chat Hub — satu layar perintah untuk semua peserta.
 * Framework-only (tanpa AndroidX / coroutine): daftar pesan memakai
 * ListView, panggilan API jalan di Thread latar + Handler.
 *
 * Peserta API (mis. Hermes): dijawab OTOMATIS lewat API, karena
 * mereka punya endpoint resmi OpenAI-compatible.
 *
 * Peserta Muse — Auto-Kirim (BETA, default ON per grup):
 * Tiap perintah President dikirim OTOMATIS ke chat utama tiap akun
 * Muse, SERENTAK (v1.4.0): tiap akun jalan di proses WebView-nya
 * sendiri (slot :webview1..:webview5), jadi semua perintah
 * dikirim sekaligus, bukan antre satu per satu. WebView profil
 * itu dibuka, perintah diketik + dikirim lewat JavaScript, lalu
 * aplikasi menunggu jawaban Muse dan membawanya kembali ke grup.
 * Jadi secara tidak langsung Muse mengerjakan perintah itu sendiri
 * di chat utamanya — persis yang diminta pengguna. Kalau
 * Auto-Kirim dimatikan di grup, kembali ke relay manual (buka
 * Muse, kirim sendiri, tempel jawaban).
 *
 * Pengiriman TERVERIFIKASI (v1.4.0): status "Terkirim" dulu hanya
 * memastikan tombol kirim ditekan, dan pengguna membuktikan itu
 * bisa palsu (26 Nov 11:06 WIB: di chat Muse-nya tidak ada pesan
 * apapun). Sekarang WebView memastikan dua hal dulu: teks perintah
 * benar-benar masuk ke kolom chat (dibaca ulang), DAN pesan itu
 * benar-benar muncul di halaman chat. Kalau tidak, dilaporkan
 * gagal — bukan "Terkirim".
 *
 * Antrean perintah (v1.4.0): kalau Auto-Kirim sedang berjalan,
 * perintah baru tidak lagi ditolak — perintah itu masuk antrean
 * dan dikirim otomatis begitu giliran ini selesai.
 *
 * Kirim-secepatnya + kumpul jawaban (v1.4.1): mode PARALLEL
 * dipisah jadi dua tahap. Tahap KIRIM: begitu pengiriman tiap Muse
 * terverifikasi, WebView-nya LANGSUNG ditutup (tidak menunggu
 * jawaban sampai 5 menit) — ini yang membuat giliran 26 Nov 16:12
 * mati di tengah jalan, karena WebView yang dibiarkan terbuka
 * dimatikan sistem di HP RAM kecil. Tahap KUMPUL: grup membuka
 * lagi WebView tiap Muse satu per satu untuk mengambil jawaban
 * yang sudah jadi (maks 5x percobaan, jeda 90 detik antar
 * percobaan). Tiap perintah baru juga mematikan dulu semua
 * WebView lama yang tidak sempat mati. Rantai REVIEW/RELAY tetap
 * mode penuh (kirim + tunggu jawaban dalam satu WebView).
 *
 * Satu proses WebView (v1.4.2): v1.4.0/v1.4.1 memakai 5 slot proses
 * (:webview1..5) supaya perintah dikirim serentak, tapi APK dengan
 * slot itu gagal dipasang di HP pengguna ("Ada masalah saat
 * mengurai paket") padahal v1.3.1 tanpa slot terpasang normal.
 * Sejak v1.4.2, Auto-Kirim kembali ke SATU proses :webview yang
 * dipakai bergantian: tahap KIRIM mengirim ke tiap Muse satu per
 * satu (WebView langsung ditutup begitu terkirim — tetap cepat,
 * tidak menunggu jawaban), lalu tahap KUMPUL mengambil jawaban
 * satu per satu. Manifest kembali sederhana seperti v1.3.1.
 *
 * Tampilan status di grup dibuat SINGKAT — tanpa tulisan MENUNGGU
 * dan tanpa pengulangan perintah/tugas (perintah lengkap disimpan
 * di pesan, tapi tidak ditampilkan):
 * - "Muse 26 - Mengirim perintah…" (WebView sedang dibuka/dikirim)
 * - "Muse 26 - Terkirim dan melakukan tugas!" (SUDAH dipastikan
 *   terkirim — pesan benar-benar terlihat di chat Muse)
 * - Setelah itu isi pesan diganti jawaban Muse yang sebenarnya.
 *   Perintah relay juga meminta Muse mengawali jawabannya dengan
 *   "Siap laksanakan dan dikerjakan!", lalu melaporkan hasilnya.
 * - Kalau Auto-Kirim gagal: "Muse 26 - Auto-Kirim gagal: <alasan>.
 *   Ketuk untuk kirim manual." — ketuk pesannya untuk relay manual.
 *
 * Pemulihan: peta giliran yang sedang berjalan disimpan (Stores),
 * jadi kalau aplikasi sempat tertutup saat WebView masih bekerja,
 * giliran itu dipulihkan saat aplikasi dibuka lagi.
 *
 * Mode:
 * - PARALLEL: semua peserta menjawab perintah yang sama.
 * - REVIEW: peserta berikutnya meninjau hasil peserta sebelumnya.
 * - RELAY: hasil peserta sebelumnya jadi input peserta berikutnya.
 * Di REVIEW/RELAY dengan Auto-Kirim ON, rantai berjalan sendiri
 * melewati peserta Muse; kalau satu gagal, rantai berhenti dan
 * pengguna melanjutkan manual lewat tombol "Lanjutkan rantai".
 *
 * Peran:
 * - PRESIDENT = pengguna (pemilik grup). Pesan pengguna tampil
 *   sebagai "President (Kamu)" supaya semua peserta tahu siapa
 *   yang memerintah.
 * - ADMIN = 1 peserta yang ditunjuk pengguna (tombol "Atur Admin"
 *   di layar grup). Admin mendengarkan perintah President duluan:
 *   di REVIEW/RELAY rantai dimulai dari admin, dan perintah yang
 *   sampai ke admin diberi penanda peran admin. Admin bisa 1 akun
 *   Muse atau 1 peserta API.
 *
 * Konteks: relay ke Muse membawa 50 pesan terakhir grup (dulu 6),
 * dan peserta API juga menerima 50 pesan terakhir sebagai konteks.
 *
 * Like / Ack (siapa yang paham & mengerjakan):
 * Di bawah tiap perintah President tampil daftar seperti "likes":
 * siapa yang sudah paham & sedang mengerjakan (👍), siapa yang
 * sudah selesai (✅), dan siapa yang belum (⏳).
 * - Peserta API: ditandai OTOMATIS (mengerjakan saat panggilan API
 *   dimulai, selesai saat jawabannya tiba).
 * - Akun Muse: ditandai OTOMATIS saat Auto-Kirim memastikan pesan
 *   terkirim, dan jadi ✅ selesai saat jawabannya kembali. Dalam
 *   mode manual, ditandai oleh pengguna lewat "Muse aktif & paham".
 */
class GroupChatActivity : Activity() {

    private lateinit var group: Group
    private var messages: MutableList<ChatMessage> = mutableListOf()
    private lateinit var adapter: MessageAdapter
    private lateinit var messagesList: ListView
    private val mainHandler = Handler(Looper.getMainLooper())

    // State rantai REVIEW / RELAY (hanya di memori, tidak disimpan).
    private var chainIndex = -1
    private var chainText: String = ""
    private var chainActive: Boolean = false
    /** ID pesan perintah President yang sedang berjalan (untuk Like/Ack). */
    private var currentCommandId: String = ""

    // ---------- State Auto-Kirim (hanya di memori, kecuali peta giliran) ----------
    private var autoRunning: Boolean = false
    private var autoStopRequested: Boolean = false
    private var autoMode: String = "parallel" // "parallel" atau "chain"
    private var autoPhase: String = "send" // "send" (kirim) atau "collect" (kumpul jawaban)
    private var autoPrompt: String = ""
    private var autoHistory: List<ChatMessage> = emptyList()
    private var autoCommandId: String = ""
    private var autoRunStartMs: Long = 0L
    private var autoPollRunnable: Runnable? = null
    /** Perintah yang dikirim saat Auto-Kirim sedang berjalan (dikirim otomatis setelahnya). */
    private val pendingQueue: MutableList<String> = mutableListOf()
    /** Satu status per anggota Muse yang sedang dikirim. */
    private var autoStates: MutableList<AutoMemberState> = mutableListOf()
    /** Anggota yang WebView kirimnya sedang berjalan (tahap send, satu per satu). */
    private var sendCurrent: AutoMemberState? = null
    /** Anggota yang sedang dikumpulkan jawabannya (tahap collect, satu per satu). */
    private var collectCurrent: AutoMemberState? = null
    /** Ada penjadwalan ulang collect yang menunggu (jangan dijadwalkan dua kali). */
    private var collectScheduled: Boolean = false

    data class AutoMemberState(
        val member: Member,
        val msgId: String,
        var jobId: String,
        val slot: Int, // disimpan untuk kompatibilitas peta giliran lama; v1.4.2 selalu pakai proses :webview
        var terminal: Boolean = false,
        var sentConfirmed: Boolean = false,
        var replyReceived: Boolean = false,
        var collectRetries: Int = 0,
        var lastCollectAttemptMs: Long = 0L,
        var launched: Boolean = false
    )

    companion object {
        private const val REQ_AUTO_TEST = 9001
        /** Batas satu akun Muse di Auto-Kirim (WebView tidak memberi kabar). */
        private const val AUTO_MEMBER_TIMEOUT_MS = 6 * 60_000L
        /** Maksimal percobaan kumpul jawaban per anggota (sebelum dilaporkan gagal). */
        private const val MAX_COLLECT_RETRIES = 5
        /** Jeda minimal antar percobaan kumpul jawaban untuk anggota yang sama. */
        private const val COLLECT_RETRY_DELAY_MS = 90_000L
    }

    data class Member(val senderId: String, val name: String, val isApi: Boolean, val api: ApiParticipant? = null, val profile: Profile? = null)

    private fun members(): List<Member> {
        val profiles = Stores.listProfiles(this).associateBy { it.id }
        val apis = Stores.listApiParticipants(this).associateBy { it.id }
        return group.memberIds.mapNotNull { id ->
            when {
                id.startsWith("muse:") -> profiles[id.removePrefix("muse:")]?.let { Member(id, it.name, false, profile = it) }
                id.startsWith("api:") -> apis[id.removePrefix("api:")]?.let { Member(id, it.name, true, api = it) }
                else -> null
            }
        }
    }

    /** Admin grup (null kalau belum diatur). */
    private fun adminMember(): Member? = members().find { it.senderId == group.adminId }

    private fun isAdmin(m: Member): Boolean = group.adminId != null && m.senderId == group.adminId

    /** Nama tampil peserta; admin diberi mahkota supaya kelihatan di riwayat. */
    private fun displayName(m: Member): String = if (isAdmin(m)) "👑 ${m.name} (Admin)" else m.name

    /** Urutan peserta dengan admin paling depan (untuk REVIEW/RELAY). */
    private fun orderedMembers(): List<Member> {
        val mems = members()
        val admin = mems.find { it.senderId == group.adminId } ?: return mems
        return listOf(admin) + mems.filter { it != admin }
    }

    private fun updateModeInfo() {
        val admin = adminMember()?.name ?: "belum diatur"
        val autoTxt = if (group.autoSend) {
            "Auto-Kirim: ON — perintah dikirim SERENTAK ke chat utama tiap Muse (satu WebView per Muse), jawaban kembali ke grup. "
        } else {
            "Auto-Kirim: OFF — Muse dijawab lewat relay manual (buka Muse, kirim sendiri, tempel jawaban). "
        }
        findViewById<TextView>(R.id.modeInfo).text =
            "Mode ${group.mode.name} — President: kamu. Admin: $admin. Peserta: ${members().joinToString(", ") { it.name }}. " +
            autoTxt + "Hermes/API dijawab otomatis. Konteks relay: 50 pesan terakhir."
    }

    private fun showAdminDialog() {
        val mems = members()
        if (mems.isEmpty()) {
            Toast.makeText(this, "Grup belum punya peserta", Toast.LENGTH_SHORT).show()
            return
        }
        val names = mems.map { (if (isAdmin(it)) "👑 " else "") + it.name + if (it.isApi) " (API)" else " (Muse)" }.toTypedArray()
        val items = names + "Hapus admin (tidak ada admin)"
        AlertDialog.Builder(this)
            .setTitle("Pilih Admin grup — admin mendengar perintah President duluan")
            .setItems(items) { _, which ->
                val chosen = if (which < mems.size) mems[which].senderId else null
                Stores.setGroupAdmin(this, group.id, chosen)
                group = Stores.listGroups(this).find { it.id == group.id } ?: group
                updateModeInfo()
                refresh()
                Toast.makeText(
                    this,
                    if (chosen == null) "Admin grup dihapus" else "Admin grup: ${mems[which].name}",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_group_chat)

        val groupId = intent.getStringExtra("group_id").orEmpty()
        group = Stores.listGroups(this).find { it.id == groupId } ?: run {
            Toast.makeText(this, "Grup tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        title = "Grup: ${group.name} • ${group.mode.name}"

        messagesList = findViewById(R.id.messagesRecycler)
        adapter = MessageAdapter(
            onClick = { msg -> onMessageClicked(msg) },
            ackLine = { msg -> ackLineFor(msg) }
        )
        messagesList.adapter = adapter

        val input = findViewById<EditText>(R.id.inputText)
        val sendBtn = findViewById<Button>(R.id.sendButton)
        val continueBtn = findViewById<Button>(R.id.continueChainButton)

        sendBtn.setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            input.setText("")
            if (autoRunning) {
                // Perintah baru tidak ditolak — masuk antrean, dikirim
                // otomatis begitu giliran ini selesai.
                pendingQueue.add(text)
                Toast.makeText(this, "Auto-Kirim sedang berjalan — perintahmu masuk antrean dan dikirim otomatis setelah giliran ini selesai (antrean: ${pendingQueue.size})", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            sendUserPrompt(text)
        }
        continueBtn.setOnClickListener { continueChain() }
        findViewById<Button>(R.id.adminButton).setOnClickListener { showAdminDialog() }
        findViewById<Button>(R.id.autoSendButton).setOnClickListener {
            val next = !group.autoSend
            Stores.setGroupAutoSend(this, group.id, next)
            group = Stores.listGroups(this).find { it.id == group.id } ?: group
            updateModeInfo()
            refresh()
            Toast.makeText(
                this,
                if (next) "Auto-Kirim dinyalakan — perintah akan dikirim otomatis ke chat utama tiap Muse"
                else "Auto-Kirim dimatikan — kembali ke relay manual",
                Toast.LENGTH_LONG
            ).show()
        }
        findViewById<Button>(R.id.stopAutoButton).setOnClickListener { stopAutoRun() }

        updateModeInfo()
        refresh()
        // Pulihkan giliran Auto-Kirim yang sempat terhenti karena
        // aplikasi tertutup saat WebView masih bekerja.
        recoverAutoRun()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_AUTO_TEST) {
            val report = data?.getStringExtra(WebActivity.EXTRA_AUTO_RESULT_REPORT)
                ?: "Tes tidak mengembalikan laporan."
            AlertDialog.Builder(this)
                .setTitle("Hasil Tes Auto-Kirim")
                .setMessage(report + "\n\nKalau kolom chat TIDAK KETEMU, kirim laporan ini ke pembuat aplikasi supaya polanya diperbaiki.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        // Muat ulang grup (admin / Auto-Kirim bisa berubah lewat dialog).
        group = Stores.listGroups(this).find { it.id == group.id } ?: group
        updateModeInfo()
        messages = Stores.listMessages(this, group.id).toMutableList()
        adapter.submit(messages)
        if (messages.isNotEmpty()) messagesList.setSelection(messages.size - 1)
        findViewById<Button>(R.id.continueChainButton).visibility =
            if (chainActive && !autoRunning) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.stopAutoButton).visibility =
            if (autoRunning) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.autoSendButton).text =
            if (group.autoSend) "⚡ Auto-Kirim: ON" else "⚡ Auto-Kirim: OFF"
    }

    private fun addMessage(sender: String, senderId: String, text: String, pending: Boolean = false, replyToId: String? = null, relayText: String? = null): ChatMessage {
        val m = ChatMessage(UUID.randomUUID().toString(), group.id, sender, senderId, text, System.currentTimeMillis(), pending, replyToId, relayText)
        Stores.addMessage(this, m)
        refresh()
        return m
    }

    /** Baris Like/Ack di bawah pesan perintah President. */
    private fun ackLineFor(msg: ChatMessage): String {
        if (msg.senderId != "user") return ""
        val acks = Stores.acksForMessage(this, group.id, msg.id)
        val working = acks.filter { it.status == AckStatus.WORKING }.map { it.senderName }
        val done = acks.filter { it.status == AckStatus.DONE }.map { it.senderName }
        val ackedIds = acks.map { it.senderId }.toSet()
        val missing = members().filter { it.senderId !in ackedIds }.map { displayName(it) }
        val parts = mutableListOf<String>()
        if (working.isNotEmpty()) parts.add("👍 Paham & mengerjakan: ${working.joinToString(", ")}")
        if (done.isNotEmpty()) parts.add("✅ Selesai: ${done.joinToString(", ")}")
        if (missing.isNotEmpty()) parts.add("⏳ Belum: ${missing.joinToString(", ")}")
        return parts.joinToString(" • ")
    }

    private fun sendUserPrompt(text: String) {
        // Matikan dulu WebView lama yang tidak sempat mati (v1.4.1) —
        // kalau tidak, giliran baru kekurangan RAM dan ikut mati.
        if (group.autoSend) killStaleWebViews()
        val cmd = addMessage("President (Kamu)", "user", text)
        currentCommandId = cmd.id
        chainActive = false
        chainIndex = -1
        when (group.mode) {
            GroupMode.PARALLEL -> {
                if (group.autoSend) runAutoParallel(text, cmd.id) else runParallel(text, cmd.id)
            }
            GroupMode.REVIEW, GroupMode.RELAY -> {
                chainActive = true
                chainIndex = 0
                chainText = text
                continueChain()
            }
        }
    }

    private fun runParallel(prompt: String, commandId: String) {
        val history = Stores.listMessages(this, group.id)
        // Admin didahulukan supaya jawabannya muncul paling atas.
        // Pesan status SINGKAT: tanpa pengulangan perintah, tanpa MENUNGGU.
        // Perintah lengkap tersimpan di relayText (untuk Buka Muse manual).
        for (m in orderedMembers()) {
            if (m.isApi) {
                callApi(m, prompt, history)
            } else {
                val relay = buildRelayPrompt(prompt, history, m.name, isAdmin(m))
                addMessage(
                    displayName(m), m.senderId,
                    "${displayName(m)} - Perintah siap. Ketuk untuk buka Muse.",
                    pending = true,
                    replyToId = commandId,
                    relayText = relay
                )
            }
        }
    }

    // ---------- Auto-Kirim: kirim SERENTAK ke chat utama tiap Muse ----------

    /** Mode PARALLEL, tahap KIRIM (v1.4.2): kirim ke tiap Muse satu per satu, WebView langsung ditutup begitu terkirim. */
    private fun runAutoParallel(prompt: String, commandId: String) {
        val history = Stores.listMessages(this, group.id)
        autoMode = "parallel"
        autoPhase = "send"
        autoRunning = true
        autoStopRequested = false
        autoCommandId = commandId
        autoPrompt = prompt
        autoHistory = history
        autoRunStartMs = System.currentTimeMillis()
        autoStates = mutableListOf()
        sendCurrent = null
        collectCurrent = null
        collectScheduled = false
        val museMembers = orderedMembers().filter { !it.isApi }
        // Peserta API tetap dijawab lewat API, paralel seperti biasa.
        for (m in orderedMembers()) {
            if (m.isApi) callApi(m, prompt, history)
        }
        // Status dibuat untuk semua Muse sekaligus; WebView dibuka
        // satu per satu (satu proses :webview dipakai bergantian).
        museMembers.forEachIndexed { index, m ->
            val relay = buildRelayPrompt(prompt, history, m.name, isAdmin(m))
            val msg = addMessage(
                displayName(m), m.senderId,
                "${displayName(m)} - Mengirim perintah…",
                pending = true,
                replyToId = commandId,
                relayText = relay
            )
            val jobId = UUID.randomUUID().toString()
            autoStates.add(AutoMemberState(m, msg.id, jobId, index + 1))
        }
        persistAutoRun()
        refresh()
        launchNextSend()
        scheduleAutoPoll()
    }

    /** Kirim ke anggota Muse berikutnya (satu proses :webview dipakai bergantian). */
    private fun launchNextSend() {
        if (!autoRunning || autoMode != "parallel" || autoPhase != "send") return
        if (sendCurrent != null) return
        val st = autoStates.firstOrNull { !it.launched && !it.terminal } ?: return
        st.launched = true
        sendCurrent = st
        persistAutoRun()
        val relay = Stores.listMessages(this, group.id).find { it.id == st.msgId }?.relayText
            ?: buildRelayPrompt(autoPrompt, autoHistory, st.member.name, isAdmin(st.member))
        val marker = autoPrompt.take(60)
        waitWebViewFree(0) { launchAutoWebView(st.member, relay, st.jobId, marker, sendOnly = true) }
    }

    /** Tahap KUMPUL jawaban (v1.4.1): ambil jawaban tiap Muse satu per satu. */
    private fun startCollectPass() {
        autoPhase = "collect"
        autoRunStartMs = System.currentTimeMillis()
        collectCurrent = null
        collectScheduled = false
        persistAutoRun()
        refresh()
        if (autoStates.none { it.sentConfirmed && !it.terminal }) {
            // Tidak ada yang berhasil terkirim — giliran selesai.
            finishAutoRun()
            return
        }
        startNextCollect()
    }

    /** Kumpulkan jawaban anggota berikutnya (satu WebView, slot 1). */
    private fun startNextCollect() {
        if (!autoRunning || autoMode != "parallel" || autoPhase != "collect") return
        if (collectCurrent != null || collectScheduled) return
        val st = autoStates.firstOrNull { it.sentConfirmed && !it.terminal && !it.replyReceived } ?: run {
            finishAutoRun()
            return
        }
        if (st.collectRetries >= MAX_COLLECT_RETRIES) {
            finalizeAutoMember(st, null, "jawaban belum kembali setelah dicek ${MAX_COLLECT_RETRIES}x — buka Muse untuk melihat jawabannya")
            startNextCollect()
            return
        }
        val waitMs = COLLECT_RETRY_DELAY_MS - (System.currentTimeMillis() - st.lastCollectAttemptMs)
        if (st.lastCollectAttemptMs > 0 && waitMs > 0) {
            // Beri Muse waktu bekerja sebelum dicek lagi.
            collectScheduled = true
            mainHandler.postDelayed({
                collectScheduled = false
                startNextCollect()
            }, waitMs)
            return
        }
        // Job baru tiap percobaan supaya file lama tidak terbaca ulang.
        deleteAutoJob(st.jobId)
        st.jobId = UUID.randomUUID().toString()
        st.lastCollectAttemptMs = System.currentTimeMillis()
        collectCurrent = st
        persistAutoRun()
        val marker = autoPrompt.take(60)
        waitWebViewFree(0) {
            launchAutoWebView(st.member, autoPrompt, st.jobId, marker, collect = true)
        }
    }

    /**
     * Buka WebView Auto-Kirim untuk satu Muse (v1.4.2: SATU proses
     * :webview dipakai bergantian — 5 slot proses v1.4.0/v1.4.1
     * dihapus karena APK-nya gagal dipasang di HP pengguna).
     */
    private fun launchAutoWebView(member: Member, relay: String, jobId: String, marker: String, sendOnly: Boolean = false, collect: Boolean = false) {
        val profile = member.profile ?: return
        val i = Intent(this, WebActivity::class.java).apply {
            putExtra(WebActivity.EXTRA_PROFILE_ID, profile.id)
            putExtra(WebActivity.EXTRA_PROFILE_NAME, profile.name)
            putExtra(WebActivity.EXTRA_AUTO_TEXT, relay)
            putExtra(WebActivity.EXTRA_AUTO_JOB_ID, jobId)
            putExtra(WebActivity.EXTRA_AUTO_MARKER, marker)
            putExtra(WebActivity.EXTRA_AUTO_SEND_ONLY, sendOnly)
            putExtra(WebActivity.EXTRA_AUTO_COLLECT, collect)
        }
        startActivity(i)
    }

    // ---------- Proses WebView tunggal (:webview) ----------

    private fun isWebViewAlive(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses?.any { it.processName == "$packageName:webview" } == true
    }

    private fun killWebView() {
        killProcessByName("$packageName:webview")
    }

    private fun killProcessByName(processName: String) {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.runningAppProcesses
            ?.filter { it.processName == processName }
            ?.forEach { android.os.Process.killProcess(it.pid) }
    }

    /**
     * Matikan semua proses WebView lama: WebView dari giliran
     * sebelumnya yang tidak sempat mati ikut memakan RAM dan membuat
     * sistem mematikan proses giliran yang baru. Termasuk sisa proses
     * slot :webview1..5 dari v1.4.0/v1.4.1. Dipanggil tiap perintah
     * baru dikirim dan saat menekan Berhenti.
     */
    private fun killStaleWebViews() {
        killProcessByName("$packageName:webview")
        for (slot in 1..5) killProcessByName("$packageName:webview$slot")
    }

    /** Rantai REVIEW/RELAY: giliran Auto-Kirim untuk satu peserta Muse. */
    private fun startAutoChainMember(m: Member, prompt: String, history: List<ChatMessage>) {
        autoMode = "chain"
        autoRunning = true
        autoStopRequested = false
        autoCommandId = currentCommandId
        autoPrompt = prompt
        autoHistory = history
        autoRunStartMs = System.currentTimeMillis()
        val relay = buildRelayPrompt(prompt, history, m.name, isAdmin(m))
        val msg = addMessage(
            displayName(m), m.senderId,
            "${displayName(m)} - Mengirim perintah…",
            pending = true,
            replyToId = currentCommandId.ifEmpty { null },
            relayText = relay
        )
        val jobId = UUID.randomUUID().toString()
        autoStates = mutableListOf(AutoMemberState(m, msg.id, jobId, 1))
        persistAutoRun()
        refresh()
        waitWebViewFree(0) { launchAutoWebView(m, relay, jobId, prompt.take(60)) }
        scheduleAutoPoll()
    }

    /**
     * Tunggu sampai proses :webview mati (WebView giliran sebelumnya
     * sudah menutup dirinya) sebelum membuka WebView lagi dengan
     * profil lain — kalau tidak, setDataDirectorySuffix bisa
     * dipanggil dua kali dengan suffix berbeda di proses yang sama.
     */
    private fun waitWebViewFree(waitedMs: Long, onReady: () -> Unit) {
        if (!isWebViewAlive()) {
            onReady()
            return
        }
        if (waitedMs > 5000) {
            killWebView()
            mainHandler.postDelayed({ onReady() }, 500)
            return
        }
        mainHandler.postDelayed({ waitWebViewFree(waitedMs + 500, onReady) }, 500)
    }

    /** Pantau file status job semua WebView: "sent" -> "Terkirim dan melakukan tugas!". */
    private fun scheduleAutoPoll() {
        autoPollRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (!autoRunning) return
                val now = System.currentTimeMillis()
                for (st in autoStates.toList()) {
                    if (st.terminal) continue
                    if (now - autoRunStartMs > AUTO_MEMBER_TIMEOUT_MS) {
                        finalizeAutoMember(st, null, "tidak ada kabar dari WebView (waktu habis 6 menit)")
                        continue
                    }
                    val job = readAutoJob(st.jobId) ?: continue
                    when (job.optString("state")) {
                        "sent" -> {
                            if (!st.sentConfirmed) {
                                st.sentConfirmed = true
                                if (sendCurrent == st) sendCurrent = null
                                val sentText = "${displayName(st.member)} - Terkirim dan melakukan tugas!"
                                Stores.updateMessageText(this@GroupChatActivity, group.id, st.msgId, sentText)
                                Stores.setAck(this@GroupChatActivity, group.id, Ack(autoCommandId, st.member.senderId, displayName(st.member), AckStatus.WORKING, System.currentTimeMillis()))
                                persistAutoRun()
                                refresh()
                            }
                        }
                        "done" -> finalizeAutoMember(st, job.optString("reply"), null)
                        "not-ready" -> {
                            // Tahap collect: Muse belum menjawab — coba lagi nanti.
                            deleteAutoJob(st.jobId)
                            st.collectRetries++
                            st.lastCollectAttemptMs = System.currentTimeMillis()
                            if (collectCurrent == st) collectCurrent = null
                            persistAutoRun()
                        }
                        "error" -> finalizeAutoMember(st, null, job.optString("error", "gagal"))
                    }
                }
                // Tahap kirim: lanjut ke anggota berikutnya kalau tidak ada yang sedang dikirim.
                if (autoMode == "parallel" && autoPhase == "send" && sendCurrent == null) {
                    launchNextSend()
                }
                // Transisi tahap kirim -> kumpul jawaban (hanya mode paralel).
                if (autoMode == "parallel" && autoPhase == "send" && autoStates.isNotEmpty() &&
                    autoStates.all { it.terminal || it.sentConfirmed }) {
                    startCollectPass()
                    return
                }
                // Tahap collect: jalankan pengumpulan berikutnya kalau tidak ada yang jalan.
                if (autoMode == "parallel" && autoPhase == "collect") {
                    if (autoStates.isNotEmpty() && autoStates.all { it.terminal }) {
                        finishAutoRun()
                        return
                    }
                    if (collectCurrent == null) startNextCollect()
                }
                mainHandler.postDelayed(this, 2000)
            }
        }
        autoPollRunnable = r
        mainHandler.postDelayed(r, 2000)
    }

    /** Selesaikan giliran satu Muse: jawaban masuk grup; rantai lanjut ke peserta berikut. */
    private fun finalizeAutoMember(st: AutoMemberState, reply: String?, error: String?) {
        if (st.terminal) return
        st.terminal = true
        if (collectCurrent == st) collectCurrent = null
        if (sendCurrent == st) sendCurrent = null
        deleteAutoJob(st.jobId)
        val ok = reply != null && reply.isNotBlank()
        if (ok) {
            st.replyReceived = true
            Stores.markMuseReplyDone(this, st.msgId, group.id, reply!!)
            Stores.setAck(this, group.id, Ack(autoCommandId, st.member.senderId, displayName(st.member), AckStatus.DONE, System.currentTimeMillis()))
            if (chainActive) chainText = reply
        } else {
            // Gagal: tampilkan alasannya, JANGAN tulis "Terkirim".
            // Pesan tetap pending + relayText utuh -> ketuk untuk kirim manual.
            Stores.updateMessageText(this, group.id, st.msgId, "${displayName(st.member)} - Auto-Kirim gagal: ${error ?: "gagal"}. Ketuk untuk kirim manual.")
        }
        persistAutoRun()
        refresh()
        if (autoMode == "chain" && chainActive) {
            if (ok) {
                chainIndex++
                if (!autoStopRequested) {
                    continueChain()
                } else {
                    autoRunning = false
                    chainActive = false
                    stopAutoPoll()
                    Stores.clearAutoRun(this, group.id)
                    refresh()
                    drainQueue()
                }
            } else {
                // Rantai berhenti di sini; pengguna lanjut manual.
                autoRunning = false
                stopAutoPoll()
                Stores.clearAutoRun(this, group.id)
                refresh()
            }
        }
    }

    /** Semua anggota paralel selesai: tutup giliran, kirim antrean kalau ada. */
    private fun finishAutoRun() {
        stopAutoPoll()
        sendCurrent = null
        collectCurrent = null
        collectScheduled = false
        autoRunning = false
        Stores.clearAutoRun(this, group.id)
        refresh()
        drainQueue()
    }

    private fun stopAutoPoll() {
        autoPollRunnable?.let { mainHandler.removeCallbacks(it) }
        autoPollRunnable = null
    }

    /** Kirim perintah pertama dari antrean (kalau rantai tidak sedang aktif). */
    private fun drainQueue() {
        if (chainActive) return
        if (pendingQueue.isEmpty()) return
        val next = pendingQueue.removeAt(0)
        sendUserPrompt(next)
    }

    /** Tombol Berhenti: hentikan semua WebView Auto-Kirim sekarang juga. */
    private fun stopAutoRun() {
        autoStopRequested = true
        collectScheduled = false
        collectCurrent = null
        sendCurrent = null
        for (st in autoStates) {
            if (!st.terminal) writeAutoJobError(st.jobId, "dihentikan pengguna")
        }
        killStaleWebViews()
        Toast.makeText(this, "Auto-Kirim dihentikan — giliran yang belum selesai bisa dikirim manual", Toast.LENGTH_LONG).show()
    }

    private fun writeAutoJobError(jobId: String, reason: String) {
        runCatching {
            val dir = File(filesDir, "autokirim").apply { mkdirs() }
            val obj = JSONObject().apply {
                put("state", "error")
                put("error", reason)
            }
            File(dir, "$jobId.json").writeText(obj.toString())
        }
    }

    private fun readAutoJob(jobId: String): JSONObject? = runCatching {
        val f = File(File(filesDir, "autokirim"), "$jobId.json")
        if (!f.exists()) null else JSONObject(f.readText())
    }.getOrNull()

    private fun deleteAutoJob(jobId: String) {
        runCatching { File(File(filesDir, "autokirim"), "$jobId.json").delete() }
    }

    // ---------- Simpan / pulihkan giliran Auto-Kirim ----------

    /** Simpan peta giliran yang sedang berjalan (untuk pemulihan). */
    private fun persistAutoRun() {
        if (autoStates.isEmpty()) return
        val membersArr = JSONArray()
        for (st in autoStates) {
            membersArr.put(JSONObject().apply {
                put("senderId", st.member.senderId)
                put("senderName", displayName(st.member))
                put("msgId", st.msgId)
                put("jobId", st.jobId)
                put("slot", st.slot)
                put("sentConfirmed", st.sentConfirmed)
                put("replyReceived", st.replyReceived)
                put("collectRetries", st.collectRetries)
            })
        }
        Stores.saveAutoRun(this, group.id, JSONObject().apply {
            put("commandId", autoCommandId)
            put("prompt", autoPrompt)
            put("mode", autoMode)
            put("phase", autoPhase)
            put("members", membersArr)
        })
    }

    /**
     * Pulihkan giliran Auto-Kirim yang terhenti karena aplikasi sempat
     * tertutup saat WebView masih bekerja: jawaban yang sudah ada tetap
     * masuk grup, yang prosesnya sudah mati dilaporkan gagal.
     */
    private fun recoverAutoRun() {
        val saved = Stores.loadAutoRun(this, group.id) ?: return
        val membersArr = saved.optJSONArray("members") ?: return
        if (membersArr.length() == 0) {
            Stores.clearAutoRun(this, group.id)
            return
        }
        val restored = mutableListOf<AutoMemberState>()
        for (i in 0 until membersArr.length()) {
            val o = membersArr.optJSONObject(i) ?: continue
            val senderId = o.optString("senderId")
            val member = members().find { it.senderId == senderId } ?: continue
            val msgId = o.optString("msgId")
            // Sudah selesai (jawabannya masuk grup) -> lewati.
            val cur = Stores.listMessages(this, group.id).find { it.id == msgId }
            if (cur != null && !cur.pendingMuseReply) continue
            restored.add(
                AutoMemberState(
                    member, msgId, o.optString("jobId"), o.optInt("slot", 1),
                    sentConfirmed = o.optBoolean("sentConfirmed", false),
                    replyReceived = o.optBoolean("replyReceived", false),
                    collectRetries = o.optInt("collectRetries", 0)
                )
            )
        }
        if (restored.isEmpty()) {
            Stores.clearAutoRun(this, group.id)
            return
        }
        autoMode = saved.optString("mode", "parallel")
        autoPhase = saved.optString("phase", "send")
        autoRunning = true
        autoStopRequested = false
        autoCommandId = saved.optString("commandId")
        autoPrompt = saved.optString("prompt")
        autoRunStartMs = System.currentTimeMillis()
        autoStates = restored
        collectCurrent = null
        collectScheduled = false
        // Perbaiki anggota yang prosesnya sudah mati saat aplikasi tertutup.
        for (st in autoStates.toList()) {
            val job = readAutoJob(st.jobId)
            val slotAlive = isWebViewAlive()
            if (job?.optString("state") == "done") {
                // Jawaban sudah kembali saat aplikasi mati — masukkan ke grup.
                finalizeAutoMember(st, job.optString("reply"), null)
            } else if (job?.optString("state") == "sent") {
                // Pesan SUDAH terkirim, hanya jawabannya yang belum kembali.
                st.sentConfirmed = true
            } else if (!slotAlive) {
                // WebView mati dan tidak ada kabar terkirim — gagal, jangan gantung.
                finalizeAutoMember(st, null, "terhenti karena aplikasi sempat tertutup — ketuk untuk kirim manual")
            }
        }
        if (autoStates.all { it.terminal }) {
            finishAutoRun()
        } else if (autoMode == "parallel" && autoPhase == "collect") {
            scheduleAutoPoll()
            refresh()
        } else {
            scheduleAutoPoll()
            refresh()
        }
    }

    private fun continueChain() {
        // Rantai dimulai dari ADMIN (kalau sudah diatur), baru peserta lain.
        val mems = orderedMembers()
        if (!chainActive || chainIndex < 0 || chainIndex >= mems.size) {
            // Rantai selesai: tutup giliran, kirim antrean kalau ada.
            chainActive = false
            autoRunning = false
            stopAutoPoll()
            Stores.clearAutoRun(this, group.id)
            refresh()
            drainQueue()
            return
        }
        val m = mems[chainIndex]
        val history = Stores.listMessages(this, group.id)
        if (m.isApi) {
            val prompt = if (chainIndex == 0) {
                chainText
            } else if (group.mode == GroupMode.REVIEW) {
                "Tinjau hasil peserta sebelumnya secara kritis, lalu beri versi yang lebih baik / koreksi. Hasil sebelumnya:\n\n$chainText\n\nPerintah awal pengguna ada di riwayat."
            } else {
                "Lanjutkan dari hasil peserta sebelumnya sebagai inputmu. Hasil sebelumnya:\n\n$chainText"
            }
            // Setelah API menjawab, lanjut otomatis ke peserta berikut.
            callApi(m, prompt, history) { answer ->
                chainText = answer
                chainIndex++
                if (chainIndex < mems.size) continueChain() else {
                    chainActive = false
                    autoRunning = false
                    stopAutoPoll()
                    Stores.clearAutoRun(this, group.id)
                    refresh()
                    drainQueue()
                }
            }
        } else {
            if (group.autoSend) {
                // Rantai berjalan sendiri: Auto-Kirim ke Muse ini, lalu
                // finishAutoMember melanjutkan rantai ke peserta berikut.
                startAutoChainMember(m, chainText, history)
            } else {
                // Berhenti di Muse: tunggu tempelan pengguna.
                // Status singkat; perintah lengkap ada di relayText.
                val relay = buildRelayPrompt(chainText, history, m.name, isAdmin(m))
                addMessage(
                    displayName(m), m.senderId,
                    "${displayName(m)} - Perintah siap. Ketuk untuk buka Muse, lalu ketuk Lanjutkan rantai.",
                    pending = true,
                    replyToId = currentCommandId.ifEmpty { null },
                    relayText = relay
                )
                // chainIndex tetap di peserta Muse ini; akan dilanjutkan
                // setelah jawabannya ditempel (lihat showPasteDialog).
                refresh()
            }
        }
    }

    private fun callApi(member: Member, prompt: String, history: List<ChatMessage>, onDone: ((String) -> Unit)? = null) {
        val api = member.api ?: return
        val key = Stores.getApiKey(this, api.id)
        if (key.isNullOrBlank()) {
            addMessage(displayName(member), member.senderId, "❌ API key ${member.name} tidak ditemukan. Hapus lalu tambah ulang peserta API ini.")
            onDone?.invoke("")
            return
        }
        // Like/Ack otomatis untuk peserta API: mulai mengerjakan.
        if (currentCommandId.isNotEmpty()) {
            Stores.setAck(this, group.id, Ack(currentCommandId, member.senderId, displayName(member), AckStatus.WORKING, System.currentTimeMillis()))
            refresh()
        }
        val adminNote = if (isAdmin(member)) {
            " Kamu adalah ADMIN grup ini. Perintah di bawah datang dari PRESIDENT (pemilik grup) — dengarkan dan kerjakan sebaik mungkin; jawabanmu akan diteruskan ke peserta lain sebagai dasar mereka."
        } else ""
        Thread {
            val result = HermesClient.chat(
                baseUrl = api.baseUrl,
                apiKey = key,
                model = api.model,
                systemPrompt = "Kamu adalah ${member.name} di grup chat multi-agen.$adminNote Jawab singkat dan jelas dalam Bahasa Indonesia kecuali diminta lain.",
                history = history,
                userPrompt = prompt
            )
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (result.ok) {
                    // Like/Ack otomatis: peserta API selesai menjawab.
                    if (currentCommandId.isNotEmpty()) {
                        Stores.setAck(this, group.id, Ack(currentCommandId, member.senderId, displayName(member), AckStatus.DONE, System.currentTimeMillis()))
                    }
                    addMessage(displayName(member), member.senderId, result.text)
                    onDone?.invoke(result.text)
                } else {
                    addMessage(displayName(member), member.senderId, "❌ ${member.name} gagal: ${result.text}")
                    onDone?.invoke("")
                }
            }
        }.start()
    }

    private fun buildRelayPrompt(prompt: String, history: List<ChatMessage>, forName: String, admin: Boolean = false): String {
        // Konteks grup: 50 pesan terakhir (per pesan dipotong 500 karakter
        // supaya tempelan tetap masuk akal).
        val recent = history.takeLast(50).joinToString("\n") { "[${it.sender}] ${it.text.take(500)}" }
        val roleNote = if (admin) {
            "Kamu adalah ADMIN grup ini. Perintah di bawah ini datang dari PRESIDENT (pemilik grup). Dengarkan perintah President dan kerjakan sebaik mungkin; jawabanmu akan diteruskan ke peserta lain sebagai dasar mereka.\n\n"
        } else {
            "Perintah ini datang dari President (pemilik grup).\n\n"
        }
        // Jawaban singkat dulu, baru laporan hasil — sesuai permintaan
        // pengguna: tidak ada pengulangan perintah di grup, cukup
        // "Siap laksanakan dan dikerjakan!" lalu hasil kerjanya.
        val ackInstruction = "Awali jawabanmu dengan kalimat: Siap laksanakan dan dikerjakan! Lalu kerjakan perintahnya dan laporkan hasilnya dengan singkat dan jelas, tanpa mengulang isi perintah.\n\n"
        return if (recent.isBlank()) roleNote + ackInstruction + prompt
        else roleNote + ackInstruction + "Konteks grup (50 pesan terakhir):\n$recent\n\nPerintah baru untuk $forName:\n$prompt"
    }

    private fun onMessageClicked(msg: ChatMessage) {
        if (!msg.pendingMuseReply) return
        val profileId = msg.senderId.removePrefix("muse:")
        val profile = Stores.listProfiles(this).find { it.id == profileId } ?: run {
            Toast.makeText(this, "Akun Muse tidak ditemukan", Toast.LENGTH_SHORT).show()
            return
        }
        // Perintah lengkap tersimpan di relayText (tidak ditampilkan di
        // grup). Pesan lama dari versi sebelum v1.3.0 tidak punya
        // relayText — pakai cara lama (ambil dari isi pesan).
        val relay = msg.relayText ?: msg.text.substringAfter("Perintah: ", msg.text)
            .substringBefore("\n\nKetuk pesan ini")
            .trim().ifEmpty { msg.text }

        val options = arrayOf(
            "Buka Muse (${profile.name})",
            "Tempel jawaban Muse",
            "👍 Muse aktif & paham — tandai (Like)",
            "🔍 Tes Auto-Kirim (cek deteksi kolom chat, tanpa mengirim)",
            "Lanjutkan rantai (kalau ini giliran rantai)"
        )
        AlertDialog.Builder(this)
            .setTitle("Giliran ${msg.sender}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val i = Intent(this, WebActivity::class.java).apply {
                            putExtra(WebActivity.EXTRA_PROFILE_ID, profile.id)
                            putExtra(WebActivity.EXTRA_PROFILE_NAME, profile.name)
                            putExtra(WebActivity.EXTRA_RELAY_TEXT, relay)
                        }
                        startActivity(i)
                    }
                    1 -> showPasteDialog(msg)
                    2 -> markMuseWorking(msg)
                    3 -> {
                        val i = Intent(this, WebActivity::class.java).apply {
                            putExtra(WebActivity.EXTRA_PROFILE_ID, profile.id)
                            putExtra(WebActivity.EXTRA_PROFILE_NAME, profile.name)
                            putExtra(WebActivity.EXTRA_AUTO_TEST, true)
                        }
                        startActivityForResult(i, REQ_AUTO_TEST)
                    }
                    4 -> continueChainAfterMuse()
                }
            }
            .show()
    }

    /**
     * Like/Ack manual untuk akun Muse: pengguna menandai bahwa Muse
     * sudah membaca perintah, paham, dan sedang mengerjakan — biasanya
     * setelah menempel perintah ke Muse dan melihat Muse mulai bekerja.
     * Ini konfirmasi pengguna, BUKAN deteksi otomatis (aplikasi tidak
     * bisa mengintip isi WebView Muse).
     */
    private fun markMuseWorking(msg: ChatMessage) {
        val commandId = msg.replyToId
        if (commandId.isNullOrEmpty()) {
            Toast.makeText(this, "Pesan lama ini tidak terhubung ke perintah, tidak bisa ditandai", Toast.LENGTH_SHORT).show()
            return
        }
        Stores.setAck(this, group.id, Ack(commandId, msg.senderId, msg.sender, AckStatus.WORKING, System.currentTimeMillis()))
        refresh()
        Toast.makeText(this, "${msg.sender} ditandai: paham & sedang mengerjakan 👍", Toast.LENGTH_SHORT).show()
    }

    private fun showPasteDialog(msg: ChatMessage) {
        val edit = EditText(this).apply {
            hint = "Tempel jawaban Muse di sini"
            minLines = 4
        }
        AlertDialog.Builder(this)
            .setTitle("Tempel jawaban ${msg.sender}")
            .setView(edit)
            .setPositiveButton("Simpan") { _, _ ->
                val text = edit.text.toString().trim()
                if (text.isEmpty()) {
                    Toast.makeText(this, "Jawaban kosong, tidak disimpan", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Stores.markMuseReplyDone(this, msg.id, group.id, text)
                // Like/Ack otomatis: jawaban ditempel = peserta selesai.
                msg.replyToId?.let { commandId ->
                    Stores.setAck(this, group.id, Ack(commandId, msg.senderId, msg.sender, AckStatus.DONE, System.currentTimeMillis()))
                }
                // Untuk rantai: jawaban ini jadi input peserta berikutnya.
                if (chainActive) {
                    chainText = text
                    chainIndex++
                }
                refresh()
                Toast.makeText(this, "Jawaban ${msg.sender} tersimpan di grup", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun continueChainAfterMuse() {
        if (!chainActive) {
            Toast.makeText(this, "Tidak ada rantai yang sedang berjalan", Toast.LENGTH_SHORT).show()
            return
        }
        // Jika giliran Muse belum ditempel, chainIndex masih di Muse itu.
        val pendingExists = Stores.listMessages(this, group.id).any { it.pendingMuseReply }
        if (pendingExists) {
            Toast.makeText(this, "Tempel dulu jawaban Muse-nya, baru lanjutkan rantai", Toast.LENGTH_LONG).show()
            return
        }
        continueChain()
    }

    // ---------- Adapter pesan (ListView + layout item_message) ----------

    class MessageAdapter(
        private val onClick: (ChatMessage) -> Unit,
        private val ackLine: (ChatMessage) -> String
    ) : BaseAdapter() {

        private var items: List<ChatMessage> = emptyList()
        private val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        fun submit(list: List<ChatMessage>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(parent.context)
                .inflate(R.layout.item_message, parent, false)
            val m = items[position]
            // Tanpa label MENUNGGU — statusnya sudah ada di isi pesan
            // ("Mengirim perintah…", "Terkirim dan melakukan tugas!", dst).
            v.findViewById<TextView>(R.id.msgTitle).text =
                "${m.sender} • ${fmt.format(Date(m.timestamp))}"
            v.findViewById<TextView>(R.id.msgBody).text = m.text
            val ack = ackLine(m)
            val ackView = v.findViewById<TextView>(R.id.msgAck)
            if (ack.isEmpty()) {
                ackView.visibility = View.GONE
            } else {
                ackView.visibility = View.VISIBLE
                ackView.text = ack
            }
            v.setOnClickListener { onClick(m) }
            return v
        }
    }
}
