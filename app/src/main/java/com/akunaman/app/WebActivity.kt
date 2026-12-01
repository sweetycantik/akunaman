package com.akunaman.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

/**
 * Satu WebView = satu akun Muse, di proses :webview yang terpisah.
 *
 * Isolasi: setDataDirectorySuffix(profileSuffix) dipanggil SEBELUM
 * WebView pertama dibuat di proses ini. Karena proses dimatikan
 * setiap kali activity ini selesai, profil berikutnya selalu
 * dapat suffix bersih.
 *
 * Mode manual (default): perintah disalin ke clipboard dan pengguna
 * yang menempel + menekan Kirim di Muse sendiri, lalu menempel
 * jawabannya kembali ke grup. Tidak ada klik otomatis di mode ini.
 *
 * Mode Auto-Kirim (BETA, hanya kalau grup mengaktifkannya — lihat
 * Group.autoSend): WebView ini MENGIRIM perintah pengguna ke kolom
 * chat utama muse.ai secara otomatis (isi kolom + tekan Kirim lewat
 * JavaScript), lalu MENUNGGU jawaban Muse dan membawanya kembali ke
 * grup. Ini yang diminta pengguna: tiap perintah President sampai
 * ke chat utama tiap Muse tanpa ditempel manual.
 *
 * Pengiriman SERENTAK (v1.4.0, DIHAPUS di v1.4.2): tiap akun Muse
 * sempat jalan di proses WebView-nya sendiri (slot :webview1..5),
 * tapi APK dengan slot itu gagal dipasang di HP pengguna ("Ada
 * masalah saat mengurai paket") padahal v1.3.1 tanpa slot terpasang
 * normal. Sejak v1.4.2, Auto-Kirim kembali ke SATU proses :webview
 * yang dipakai bergantian (kirim satu per satu, WebView langsung
 * ditutup begitu terkirim).
 *
 * Pengiriman TERVERIFIKASI (v1.4.0) — pelajaran dari laporan
 * pengguna 26 Nov 11:06 WIB ("di cek di musenya tidak mengirim
 * pesan apapun" padahal status bilang "Terkirim"): status
 * "Terkirim" yang lama hanya memastikan tombol kirim sudah
 * ditekan, dan itu ternyata bisa palsu (teks tidak masuk ke
 * kolom, atau tombol tidak bereaksi). Sekarang alurnya:
 *  1. Isi kolom, lalu BACA ULANG isi kolom — harus berisi perintah.
 *  2. Tekan Kirim, lalu PERIKSA pesan benar-benar muncul di chat
 *     (pesan pengguna dengan teks perintah terlihat di halaman).
 *  3. Baru setelah itu status "Terkirim dan melakukan tugas!"
 *     ditulis. Kalau pesan tidak muncul dalam 15 detik, dilaporkan
 *     gagal — bukan "Terkirim".
 *
 * Kirim-secepatnya + kumpul jawaban (v1.4.1) — pelajaran dari
 * laporan 26 Nov 16:15 WIB ("Masih tidak terkirim juga"): WebView
 * yang dibiarkan terbuka menunggu jawaban (sampai 5 menit) membuat
 * sistem mematikan prosesnya di HP RAM kecil, dan giliran pun
 * mati sebelum pesannya terkirim. Sekarang mode PARALLEL dipisah
 * jadi dua tahap: (1) KIRIM saja — begitu pengiriman terverifikasi,
 * WebView LANGSUNG ditutup (tidak menunggu jawaban), jadi memori
 * langsung bebas; (2) KUMPUL jawaban — grup membuka lagi WebView
 * tiap Muse satu per satu (mode COLLECT) untuk mengambil jawaban
 * yang sudah jadi. Mode rantai (REVIEW/RELAY) tetap memakai mode
 * penuh (kirim + tunggu jawaban dalam satu WebView) karena jawaban
 * peserta sebelumnya dibutuhkan untuk lanjut ke peserta berikut.
 *
 * Batasan jujur Auto-Kirim — baca sebelum mengandalkan:
 * - Hanya berjalan di halaman muse.ai, hanya dengan teks perintah
 *   pengguna sendiri, dan hanya kalau Auto-Kirim di grup itu ON.
 *   Tidak ada addJavascriptInterface, tidak ada impor/ekspor cookie,
 *   tidak ada auto-approve izin/kartu (semua izin WebView ditolak).
 * - Kolom chat & tombol Kirim dicari dengan beberapa pola umum
 *   (textarea / contenteditable / tombol submit / aria-label Send).
 *   Kalau Muse mengubah tampilan webnya, pola ini bisa gagal —
 *   saat itu Auto-Kirim melaporkan gagal dan grup kembali ke relay
 *   manual. Ada "Tes Auto-Kirim" di grup untuk mengecek deteksi ini.
 * - Jawaban dianggap selesai kalau Muse berhenti menghasilkan
 *   (tombol Stop hilang) DAN teks jawabannya stabil 2x pengecekan.
 *   Batas waktu: 5 menit per akun, lalu dilaporkan gagal.
 * - Mengotomasi halaman web bisa saja terdeteksi sebagai pemakaian
 *   otomatis oleh Muse — risikonya ditanggung pengguna; kalau
 *   ragu, matikan Auto-Kirim di grup dan pakai relay manual.
 */
class WebActivity : Activity() {

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_PROFILE_NAME = "profile_name"
        const val EXTRA_RELAY_TEXT = "relay_text"
        /** Mode Auto-Kirim: teks perintah yang dikirim otomatis. */
        const val EXTRA_AUTO_TEXT = "auto_text"
        /** ID job Auto-Kirim (untuk file status yang dibaca layar grup). */
        const val EXTRA_AUTO_JOB_ID = "auto_job_id"
        /** Mode tes: hanya cek deteksi kolom chat, jangan kirim apa-apa. */
        const val EXTRA_AUTO_TEST = "auto_test"
        /** Penanda verifikasi: 60 karakter awal perintah ASLI pengguna. */
        const val EXTRA_AUTO_MARKER = "auto_marker"
        /** Mode kirim saja (v1.4.1): tutup WebView begitu pengiriman terverifikasi. */
        const val EXTRA_AUTO_SEND_ONLY = "auto_send_only"
        /** Mode kumpul jawaban (v1.4.1): hanya baca jawaban, jangan kirim apa-apa. */
        const val EXTRA_AUTO_COLLECT = "auto_collect"
        /** Hasil: jawaban Muse (RESULT_OK) / alasan gagal (RESULT_CANCELED). */
        const val EXTRA_AUTO_RESULT_REPLY = "auto_reply"
        const val EXTRA_AUTO_RESULT_ERROR = "auto_error"
        const val EXTRA_AUTO_RESULT_REPORT = "auto_report"
        /** Batas fase kirim: 40 detik mencari kolom chat. */
        const val SEND_DEADLINE_MS = 90_000L
        /** Batas mode kumpul jawaban: kalau Muse belum menjawab, coba lagi nanti. */
        private const val COLLECT_DEADLINE_MS = 60_000L
        /** Batas total satu akun: 5 menit menunggu jawaban Muse. */
        const val AUTO_DEADLINE_MS = 5 * 60_000L
        const val HOME_URL = "https://muse.ai/"

        // Host yang boleh dibuka DI DALAM WebView. Login Muse memakai
        // Meta + Google, jadi keduanya diizinkan. Yang lain dibuka
        // di browser luar, bukan di dalam sesi ini.
        private val ALLOWED_HOSTS = listOf(
            "muse.ai",
            "meta.com",
            "accountscenter.meta.com",
            "accounts.google.com",
            "google.com",
            "gstatic.com",
            "googleusercontent.com"
        )

        fun isAllowedHost(host: String?): Boolean {
            if (host == null) return false
            val h = host.lowercase()
            return ALLOWED_HOSTS.any { h == it || h.endsWith(".$it") }
        }
    }

    private lateinit var webView: WebView
    private var profileId: String = ""
    private var profileName: String = ""
    private var relayText: String? = null

    // ---------- State Auto-Kirim (hanya di memori proses :webview) ----------
    private var autoText: String? = null
    private var autoJobId: String = ""
    private var autoTest: Boolean = false
    private var autoMarker: String = ""
    private var autoSendOnly: Boolean = false
    private var autoCollect: Boolean = false
    private var engineStarted: Boolean = false
    private var engineStartMs: Long = 0L
    private var setMethod: Int = 0
    private var verifyAttempts: Int = 0
    private var testAttempts: Int = 0
    private var collectAttempts: Int = 0
    private var lastReply: String = ""
    private var stableCount: Int = 0
    private var engineDone: Boolean = false
    private val autoHandler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        profileName = intent.getStringExtra(EXTRA_PROFILE_NAME).orEmpty()
        relayText = intent.getStringExtra(EXTRA_RELAY_TEXT)
        autoText = intent.getStringExtra(EXTRA_AUTO_TEXT)
        autoJobId = intent.getStringExtra(EXTRA_AUTO_JOB_ID).orEmpty()
        autoTest = intent.getBooleanExtra(EXTRA_AUTO_TEST, false)
        autoMarker = intent.getStringExtra(EXTRA_AUTO_MARKER).orEmpty()
        autoSendOnly = intent.getBooleanExtra(EXTRA_AUTO_SEND_ONLY, false)
        autoCollect = intent.getBooleanExtra(EXTRA_AUTO_COLLECT, false)
        val profile = Stores.listProfiles(this).find { it.id == profileId }
        if (profile == null) {
            Toast.makeText(this, "Akun tidak ditemukan", Toast.LENGTH_SHORT).show()
            finishAndKill()
            return
        }

        // HARUS sebelum WebView pertama di proses ini.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WebView.setDataDirectorySuffix(profile.webViewSuffix())
        }

        setContentView(R.layout.activity_web)
        title = "Muse — $profileName"
        actionBar?.setDisplayHomeAsUpEnabled(true)

        val banner = findViewById<TextView>(R.id.relayBanner)
        val copyBtn = findViewById<Button>(R.id.copyRelayButton)
        if (autoText != null || autoTest) {
            // Mode Auto-Kirim: jangan tampilkan perintah panjang di sini,
            // cukup status singkat. Perintah dikirim otomatis (bukan ditempel).
            banner.text = if (autoTest) {
                "🔍 Tes Auto-Kirim: mengecek apakah kolom chat Muse bisa ditemukan di halaman ini. Tidak ada pesan yang dikirim."
            } else {
                "⚡ Auto-Kirim aktif untuk $profileName: perintah grup dikirim otomatis ke chat utama akun ini, lalu jawabannya dibawa kembali ke grup. Biarkan layar ini terbuka sampai selesai (maks 5 menit). Tekan Kembali untuk membatalkan."
            }
            banner.visibility = android.view.View.VISIBLE
            copyBtn.visibility = android.view.View.GONE
        } else if (!relayText.isNullOrBlank()) {
            banner.text = "Perintah dari grup (disalin ke clipboard):\n\n$relayText\n\nTempel di kolom chat Muse di bawah, lalu tekan Kirim di Muse sendiri. Setelah Muse menjawab, kembali ke grup dan tempel jawabannya."
            banner.visibility = android.view.View.VISIBLE
            copyBtn.visibility = android.view.View.VISIBLE
            copyToClipboard(relayText!!)
            copyBtn.setOnClickListener { copyToClipboard(relayText!!) }
        }

        webView = findViewById(R.id.webView)
        webView.settings.apply {
            javaScriptEnabled = true // dibutuhkan muse.ai
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // Jangan ubah User-Agent: jangan menyamar jadi browser lain.
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                // Mulai mesin Auto-Kirim sekali saja (abaikan navigasi berikutnya).
                if ((autoText != null || autoTest) && !engineStarted) {
                    engineStarted = true
                    engineStartMs = System.currentTimeMillis()
                    if (autoTest) {
                        autoHandler.postDelayed({ testTick() }, 1200)
                    } else if (autoCollect) {
                        // Mode kumpul jawaban: jangan kirim apa-apa,
                        // langsung baca jawaban yang sudah ada.
                        writeJob("collecting", null, null)
                        autoHandler.postDelayed({ collectTick() }, 1200)
                    } else {
                        writeJob("sending", null, null)
                        autoHandler.postDelayed({ setTick() }, 1200)
                    }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return if (isAllowedHost(uri.host)) {
                    false // biarkan WebView yang memuat
                } else {
                    // Link luar: buka di browser sistem, jangan di sesi ini.
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }
                    true
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                // Jangan pernah lanjut kalau sertifikat bermasalah.
                handler.cancel()
                Toast.makeText(this@WebActivity, "Koneksi tidak aman, halaman diblokir.", Toast.LENGTH_LONG).show()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Tolak semua izin WebView (kamera/mikrofon/lokasi).
                // Kalau butuh itu, pakai browser biasa, bukan di sini.
                request.deny()
                Toast.makeText(this@WebActivity, "Izin WebView ditolak demi keamanan.", Toast.LENGTH_SHORT).show()
            }
        }

        webView.loadUrl(HOME_URL)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Kembali ke daftar")
        menu.add(0, 2, 0, "Hapus data login akun ini")
        menu.add(0, 3, 0, "Salin perintah grup")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> { finishAndKill(); true }
            1 -> { finishAndKill(); true }
            2 -> { clearLoginData(); true }
            3 -> { relayText?.let { copyToClipboard(it) }; true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    // ---------- Mesin Auto-Kirim ----------

    /** File status job: dibaca layar grup untuk menampilkan status jujur. */
    private fun writeJob(state: String, reply: String?, error: String?) {
        if (autoJobId.isEmpty()) return
        runCatching {
            val dir = File(filesDir, "autokirim").apply { mkdirs() }
            val obj = JSONObject().apply {
                put("state", state)
                if (reply != null) put("reply", reply)
                if (error != null) put("error", error)
            }
            File(dir, "$autoJobId.json").writeText(obj.toString())
        }
    }

    /** evaluateJavascript mengembalikan string JSON yang dikutip — buka kutipnya. */
    private fun parseJsJson(value: String?): JSONObject? {
        if (value.isNullOrBlank() || value == "null") return null
        return runCatching {
            val unwrapped = JSONTokener(value).nextValue() as? String ?: return null
            JSONObject(unwrapped)
        }.getOrNull()
    }

    /** Penanda untuk verifikasi: kata-kata asli perintah pengguna. */
    private fun markerJson(): String =
        JSONObject.quote(autoMarker.ifEmpty { (autoText ?: "").take(60) })

    /**
     * JS langkah 1: cari kolom chat, isi dengan perintah, lalu BACA ULANG
     * isinya. Kalau kolom tetap kosong, teks tidak masuk — jangan lanjut
     * ke tombol kirim (itu yang dulu membuat status "Terkirim" palsu).
     * method 0 = native setter (textarea) / execCommand (contenteditable),
     * method 1 = execCommand insertText (cadangan).
     */
    private fun jsSetText(method: Int): String {
        val text = JSONObject.quote(autoText ?: "")
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              var composer = q('textarea') || q('[contenteditable="true"]') || q('div[role="textbox"]') || q('textarea[placeholder]');
              if(!composer){
                var t = document.body ? document.body.innerText.slice(0,3000) : '';
                var login = /masuk|log in|sign in|daftar|continue with/i.test(t);
                return JSON.stringify({state: login ? 'not-logged-in' : 'no-input'});
              }
              function readBack(){
                if(composer.tagName === 'TEXTAREA') return composer.value || '';
                return composer.innerText || '';
              }
              try {
                var text = __TEXT__;
                if(__METHOD__ === 1){
                  composer.focus();
                  try { document.execCommand('selectAll', false, null); } catch(e){}
                  document.execCommand('insertText', false, text);
                  composer.dispatchEvent(new Event('input', {bubbles:true}));
                } else if(composer.tagName === 'TEXTAREA'){
                  var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
                  setter.call(composer, '');
                  composer.dispatchEvent(new Event('input', {bubbles:true}));
                  setter.call(composer, text);
                  composer.dispatchEvent(new Event('input', {bubbles:true}));
                } else {
                  composer.focus();
                  try { document.execCommand('selectAll', false, null); } catch(e){}
                  try { document.execCommand('delete', false, null); } catch(e){}
                  document.execCommand('insertText', false, text);
                  composer.dispatchEvent(new Event('input', {bubbles:true}));
                }
              } catch(e){ return JSON.stringify({state:'error', detail:'gagal mengisi kolom: ' + e.message}); }
              var txt = readBack();
              return JSON.stringify({state: txt.trim().length > 0 ? 'set' : 'set-empty', len: txt.length, preview: txt.slice(0, 80)});
            })();
        """.trimIndent()
            .replace("__TEXT__", text)
            .replace("__METHOD__", method.toString())
    }

    /** JS langkah 2: tekan tombol Kirim (atau Enter sebagai cadangan). */
    private fun jsClickSend(): String {
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              var btn = q('button[type="submit"]') || q('button[aria-label*="Send" i]') || q('button[aria-label*="Kirim" i]') || q('button[aria-label*="Submit" i]') || q('[data-testid*="send" i]');
              if(btn && !btn.disabled){ btn.click(); return JSON.stringify({state:'clicked', method:'tombol kirim'}); }
              var composer = q('textarea') || q('[contenteditable="true"]') || q('div[role="textbox"]');
              if(composer){
                try {
                  composer.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', code:'Enter', bubbles:true, cancelable:true}));
                  composer.dispatchEvent(new KeyboardEvent('keyup', {key:'Enter', code:'Enter', bubbles:true, cancelable:true}));
                  return JSON.stringify({state:'clicked', method:'tombol Enter'});
                } catch(e){ return JSON.stringify({state:'error', detail:'gagal menekan kirim: ' + e.message}); }
              }
              return JSON.stringify({state:'no-button'});
            })();
        """.trimIndent()
    }

    /**
     * JS langkah 3 (VERIFIKASI): apakah pesan benar-benar muncul di chat?
     * Dianggap terkirim hanya kalau pesan pengguna dengan teks perintah
     * terlihat di halaman, ATAU kolom sudah kosong dan teks perintah
     * ada di isi halaman (bukan lagi di kolom). Kalau tidak, status
     * "Terkirim" TIDAK boleh ditulis.
     */
    private fun jsVerifySent(): String {
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              function qa(s){ try { return document.querySelectorAll(s); } catch(e){ return []; } }
              var mark = __MARKER__;
              var composer = q('textarea') || q('[contenteditable="true"]') || q('div[role="textbox"]');
              var compText = '';
              if(composer){ compText = composer.tagName === 'TEXTAREA' ? (composer.value || '') : (composer.innerText || ''); }
              var compEmpty = compText.trim().length === 0;
              var userMsgFound = false;
              var nodes = qa('[data-message-author-role="user"]');
              for(var i=0;i<nodes.length;i++){ if(((nodes[i].innerText || '').indexOf(mark) >= 0)){ userMsgFound = true; break; } }
              var bodyHas = false;
              if(mark){ var all = document.body ? document.body.innerText : ''; bodyHas = all.indexOf(mark) >= 0; }
              var sent = userMsgFound || (compEmpty && bodyHas);
              return JSON.stringify({sent: sent, composerEmpty: compEmpty, userMsgFound: userMsgFound, bodyHas: bodyHas});
            })();
        """.trimIndent()
            .replace("__MARKER__", markerJson())
    }

    /** JS: apakah Muse masih menghasilkan? Kalau tidak, ambil jawaban terakhir. */
    private fun jsPoll(): String {
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              function qa(s){ try { return document.querySelectorAll(s); } catch(e){ return []; } }
              var stopBtn = q('button[aria-label*="Stop" i]') || q('button[aria-label*="Berhenti" i]') || q('[data-testid*="stop" i]');
              var reply = '';
              var nodes = qa('[data-message-author-role="assistant"]');
              if(nodes.length){ reply = nodes[nodes.length-1].innerText || ''; }
              if(!reply){
                var all = document.body ? document.body.innerText : '';
                var mark = __MARKER__;
                var idx = mark ? all.lastIndexOf(mark) : -1;
                if(idx >= 0){ reply = all.slice(idx + mark.length).trim(); }
              }
              return JSON.stringify({generating: !!stopBtn, reply: (reply || '').slice(0, 8000)});
            })();
        """.trimIndent()
            .replace("__MARKER__", markerJson())
    }

    /** JS tes: laporkan apa saja yang bisa ditemukan di halaman (tanpa mengirim). */
    private fun jsTest(): String {
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              function qa(s){ try { return document.querySelectorAll(s); } catch(e){ return []; } }
              var composer = q('textarea') || q('[contenteditable="true"]') || q('div[role="textbox"]');
              var btns = [];
              var allBtns = qa('button');
              for(var i=0;i<allBtns.length && btns.length<12;i++){
                var label = (allBtns[i].getAttribute('aria-label') || allBtns[i].textContent || '').trim().slice(0,40);
                if(label) btns.push(label);
              }
              return JSON.stringify({
                url: location.href,
                composer: composer ? (composer.tagName + ' | ' + (composer.getAttribute('placeholder') || composer.className || '').toString().slice(0,60)) : 'TIDAK KETEMU',
                sendBtn: !!(q('button[type="submit"]') || q('button[aria-label*="Send" i]') || q('button[aria-label*="Kirim" i]')),
                assistantNodes: qa('[data-message-author-role="assistant"]').length,
                userNodes: qa('[data-message-author-role="user"]').length,
                textareas: qa('textarea').length,
                contentEditables: qa('[contenteditable="true"]').length,
                buttons: btns.join(' ; ')
              });
            })();
        """.trimIndent()
    }

    /** Langkah 1: isi kolom chat, lalu pastikan teksnya benar-benar masuk. */
    private fun setTick() {
        if (engineDone || !::webView.isInitialized) return
        if (System.currentTimeMillis() - engineStartMs > SEND_DEADLINE_MS) {
            failAuto("tidak ketemu kolom chat di muse.ai (mungkin tampilan berubah atau halaman belum selesai dimuat)")
            return
        }
        webView.evaluateJavascript(jsSetText(setMethod)) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            when (obj?.optString("state", "")) {
                "set" -> {
                    // Pastikan yang terisi memang perintah kita, bukan sisa teks lain.
                    val preview = obj.optString("preview", "")
                    val expected = (autoText ?: "").take(20)
                    if (preview.startsWith(expected) || preview.contains(expected.take(10))) {
                        clickTick()
                    } else {
                        setMethod++
                        if (setMethod > 1) {
                            failAuto("kolom chat terisi teks yang bukan perintah — kirim manual saja")
                        } else {
                            autoHandler.postDelayed({ setTick() }, 800)
                        }
                    }
                }
                "set-empty" -> {
                    // Teks tidak masuk ke kolom — coba metode isi yang lain.
                    setMethod++
                    if (setMethod > 1) {
                        failAuto("kolom chat tidak menerima teks (mungkin tampilan muse.ai berubah) — kirim manual saja")
                    } else {
                        autoHandler.postDelayed({ setTick() }, 1200)
                    }
                }
                "not-logged-in" -> {
                    // Belum login: coba lagi sampai batas waktu (40 detik).
                    autoHandler.postDelayed({ setTick() }, 1500)
                }
                "error" -> failAuto(obj.optString("detail", "gagal mengisi kolom"))
                else -> autoHandler.postDelayed({ setTick() }, 1500) // "no-input" atau hasil tak dikenal: coba lagi
            }
        }
    }

    /** Langkah 2: tekan tombol Kirim. */
    private fun clickTick() {
        if (engineDone || !::webView.isInitialized) return
        webView.evaluateJavascript(jsClickSend()) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            when (obj?.optString("state", "")) {
                "clicked" -> {
                    verifyAttempts = 0
                    autoHandler.postDelayed({ verifyTick() }, 1000)
                }
                "error" -> failAuto(obj.optString("detail", "gagal menekan kirim"))
                else -> failAuto("tombol kirim tidak ketemu di halaman — kirim manual saja")
            }
        }
    }

    /**
     * Langkah 3: VERIFIKASI terkirim. Hanya kalau pesan benar-benar
     * terlihat di chat, grup boleh menampilkan "Terkirim dan
     * melakukan tugas!". Kalau tidak muncul dalam 15 detik, gagal —
     * jangan tulis "Terkirim" palsu.
     */
    private fun verifyTick() {
        if (engineDone || !::webView.isInitialized) return
        verifyAttempts++
        if (verifyAttempts > 15) {
            failAuto("pesan tidak muncul di chat Muse setelah dikirim (tombol kirim tidak bereaksi) — kirim manual saja")
            return
        }
        webView.evaluateJavascript(jsVerifySent()) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            if (obj != null && obj.optBoolean("sent", false)) {
                writeJob("sent", null, null)
                if (autoSendOnly) {
                    // Mode kirim saja (v1.4.1): pesan sudah dipastikan
                    // ada di chat — WebView langsung ditutup supaya
                    // memori bebas; jawaban dikumpulkan belakangan.
                    finishSendOnly()
                } else {
                    lastReply = ""
                    stableCount = 0
                    autoHandler.postDelayed({ pollTick() }, 2500)
                }
            } else {
                autoHandler.postDelayed({ verifyTick() }, 1000)
            }
        }
    }

    /** Mode kirim saja: selesai, kembali ke grup, matikan proses ini. */
    private fun finishSendOnly() {
        if (engineDone) return
        engineDone = true
        setResult(Activity.RESULT_OK)
        finishAndKill()
    }

    /**
     * JS mode kumpul jawaban (v1.4.1): cari pesan pengguna dengan
     * penanda perintah, lalu ambil pesan asisten SETELAH-nya. Kalau
     * belum ada balasan (atau Muse masih menghasilkan), laporkan
     * belum siap supaya grup mencoba lagi nanti — jangan pernah
     * mengembalikan jawaban LAMA sebagai jawaban perintah ini.
     */
    private fun jsCollect(): String {
        return """
            (function(){
              function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
              function qa(s){ try { return document.querySelectorAll(s); } catch(e){ return []; } }
              var stopBtn = q('button[aria-label*="Stop" i]') || q('button[aria-label*="Berhenti" i]') || q('[data-testid*="stop" i]');
              var mark = __MARKER__;
              var nodes = qa('[data-message-author-role]');
              var markerIdx = -1, reply = '';
              for(var i=0;i<nodes.length;i++){
                var role = nodes[i].getAttribute('data-message-author-role');
                var txt = nodes[i].innerText || '';
                if(role === 'user' && mark && txt.indexOf(mark) >= 0){ markerIdx = i; reply = ''; }
                else if(role === 'assistant' && markerIdx >= 0){ reply = txt; }
              }
              var markerFound = markerIdx >= 0;
              if(!markerFound){
                var all = document.body ? document.body.innerText : '';
                var idx = mark ? all.lastIndexOf(mark) : -1;
                if(idx >= 0){ markerFound = true; reply = all.slice(idx + mark.length).trim(); }
              }
              return JSON.stringify({generating: !!stopBtn, markerFound: markerFound, reply: (reply || '').slice(0, 8000)});
            })();
        """.trimIndent()
            .replace("__MARKER__", markerJson())
    }

    /** Mode kumpul jawaban: baca jawaban, kalau belum ada tutup dan coba lagi nanti. */
    private fun collectTick() {
        if (engineDone || !::webView.isInitialized) return
        collectAttempts++
        if (System.currentTimeMillis() - engineStartMs > COLLECT_DEADLINE_MS || collectAttempts > 20) {
            notReadyAuto()
            return
        }
        webView.evaluateJavascript(jsCollect()) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            if (obj == null) {
                autoHandler.postDelayed({ collectTick() }, 3000)
                return@evaluateJavascript
            }
            val reply = obj.optString("reply", "").trim()
            val generating = obj.optBoolean("generating", false)
            val markerFound = obj.optBoolean("markerFound", false)
            if (markerFound && reply.isNotEmpty() && !generating) {
                // Jawaban sudah jadi — bawa kembali ke grup.
                doneAuto(reply)
            } else {
                autoHandler.postDelayed({ collectTick() }, 3000)
            }
        }
    }

    private fun pollTick() {
        if (engineDone || !::webView.isInitialized) return
        if (System.currentTimeMillis() - engineStartMs > AUTO_DEADLINE_MS) {
            failAuto("waktu habis 5 menit — Muse belum selesai menjawab")
            return
        }
        webView.evaluateJavascript(jsPoll()) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            if (obj == null) {
                autoHandler.postDelayed({ pollTick() }, 2500)
                return@evaluateJavascript
            }
            val generating = obj.optBoolean("generating", false)
            val reply = obj.optString("reply", "").trim()
            if (!generating && reply.isNotEmpty() && reply == lastReply) {
                stableCount++
                if (stableCount >= 2) {
                    doneAuto(reply)
                    return@evaluateJavascript
                }
            } else if (!generating && reply.isNotEmpty()) {
                lastReply = reply
                stableCount = 1
            } else {
                if (reply.isNotEmpty()) lastReply = reply
                stableCount = 0
            }
            autoHandler.postDelayed({ pollTick() }, 2500)
        }
    }

    private fun testTick() {
        if (engineDone || !::webView.isInitialized) return
        testAttempts++
        webView.evaluateJavascript(jsTest()) { value ->
            if (engineDone) return@evaluateJavascript
            val obj = parseJsJson(value)
            val report = if (obj == null) {
                "Tidak bisa membaca halaman (coba lagi)."
            } else {
                "URL: ${obj.optString("url", "")}\n" +
                    "Kolom chat: ${obj.optString("composer", "")}\n" +
                    "Tombol kirim ketemu: ${if (obj.optBoolean("sendBtn", false)) "YA" else "TIDAK"}\n" +
                    "Pesan asisten terdeteksi: ${obj.optInt("assistantNodes", 0)} • pesan pengguna: ${obj.optInt("userNodes", 0)}\n" +
                    "Textarea: ${obj.optInt("textareas", 0)} • contenteditable: ${obj.optInt("contentEditables", 0)}\n" +
                    "Tombol di halaman: ${obj.optString("buttons", "")}"
            }
            val found = obj?.optString("composer", "")?.startsWith("TIDAK") == false
            if (found || testAttempts >= 6) {
                engineDone = true
                setResult(RESULT_OK, Intent().putExtra(EXTRA_AUTO_RESULT_REPORT, report))
                finishAndKill()
            } else {
                autoHandler.postDelayed({ testTick() }, 1500)
            }
        }
    }

    private fun doneAuto(reply: String) {
        if (engineDone) return
        engineDone = true
        writeJob("done", reply, null)
        setResult(RESULT_OK, Intent().putExtra(EXTRA_AUTO_RESULT_REPLY, reply))
        Toast.makeText(this, "Jawaban $profileName diterima, kembali ke grup…", Toast.LENGTH_SHORT).show()
        finishAndKill()
    }

    private fun failAuto(reason: String) {
        if (engineDone) return
        engineDone = true
        writeJob("error", null, reason)
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_AUTO_RESULT_ERROR, reason))
        Toast.makeText(this, "Auto-Kirim gagal: $reason", Toast.LENGTH_LONG).show()
        finishAndKill()
    }

    /** Mode kumpul jawaban: Muse belum menjawab — tutup, grup akan coba lagi nanti. */
    private fun notReadyAuto() {
        if (engineDone) return
        engineDone = true
        writeJob("not-ready", null, null)
        setResult(RESULT_CANCELED)
        finishAndKill()
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Perintah grup", text))
        Toast.makeText(this, "Perintah disalin ke clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun clearLoginData() {
        if (!::webView.isInitialized) return
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        webView.clearCache(true)
        webView.clearFormData()
        webView.clearHistory()
        Toast.makeText(this, "Data login akun ini dihapus. Silakan login ulang.", Toast.LENGTH_LONG).show()
        webView.loadUrl(HOME_URL)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (autoText != null || autoTest) {
            // Membatalkan Auto-Kirim: beri tahu layar grup lewat file job,
            // supaya statusnya jujur ("gagal: dibatalkan"), bukan "Terkirim".
            if (!engineDone) {
                engineDone = true
                writeJob("error", null, "dibatalkan pengguna (tombol kembali)")
                setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_AUTO_RESULT_ERROR, "dibatalkan pengguna"))
            }
            finishAndKill()
            return
        }
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else finishAndKill()
    }

    private fun finishAndKill() {
        finish()
        // Matikan proses :webview supaya suffix profil berikutnya bersih.
        // MainActivity ada di proses utama, jadi aman.
        Handler(Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 300)
    }

    override fun onDestroy() {
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }
}
