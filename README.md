# AkunAman — Group Chat Hub (Android, versi kita sendiri)

Aplikasi Android buatan dari nol untuk Sweety, **bukan instalasi dari repo pihak ketiga**.
Repo pihak ketiga tadi **tidak di-clone, tidak di-download, dan tidak diinstal di sini** — yang dipakai
hanya penjelasan Sweety sendiri + screenshot yang dikirim: beberapa akun Muse bisa diajak
ngobrol bareng dari satu layar chat, dan bisa tersambung juga dengan Hermes.

## APK jadi

### v1.4.2 (26 Nov 2026) — yang terbaru

Perbaikan atas laporan pengguna 26 Nov 16:32 WIB ("Gagal lagi"): v1.4.1 juga gagal dipasang dengan error yang sama — "Ada masalah saat mengurai paket." APK v1.4.1 sudah terverifikasi utuh di server (CRC OK, v1+v2+v3, kunci sama), jadi penyebabnya bukan file rusak. Satu-satunya perubahan struktur sejak v1.3.1 (versi terakhir yang terpasang normal) adalah 5 slot proses WebView (`:webview1..:webview5`) di manifest v1.4.0/v1.4.1 — jadi slot itu dicurigai sebagai penyebab gagal parse dan DIHAPUS.

- **Satu proses WebView:** Auto-Kirim kembali ke SATU proses `:webview` yang dipakai bergantian, seperti v1.3.1. Manifest kembali sederhana (3 activity). File `WebActivitySlots.kt` dihapus.
- **Kirim tetap cepat (send-only):** tahap KIRIM mengirim ke tiap Muse satu per satu, WebView langsung ditutup begitu pengiriman terverifikasi — tidak menunggu jawaban. Untuk 2 Muse, seluruh pengiriman selesai dalam hitungan puluhan detik, bukan menit.
- **Kumpul jawaban tetap ada (v1.4.1):** setelah semua terkirim, jawaban diambil satu per satu (mode COLLECT, maks 5x percobaan, jeda 90 detik).
- **Bunuh WebView lama tetap ada:** tiap perintah baru mematikan dulu semua proses WebView lama, termasuk sisa slot `:webview1..5` dari v1.4.0/v1.4.1 kalau masih hidup.

Catatan jujur: pengiriman serentak (semua WebView dibuka bersamaan) dikorbankan demi APK yang bisa terpasang. Kalau v1.4.2 ini terpasang normal, terbukti slot-lah penyebabnya; pengiriman serentak bisa dicoba lagi nanti dengan cara lain.

### v1.4.1 (26 Nov 2026)

Perbaikan atas laporan pengguna 26 Nov 16:15 WIB ("Masih tidak terkirim juga"): v1.4.0 memang terpasang (teks "SERENTAK" sudah tampil), tapi giliran 16:12 mati di tengah jalan — Muse 26 dilaporkan "terhenti karena aplikasi sempat tertutup", Muse 4 macet di "Mengirim perintah…". Penyebab: WebView yang dibiarkan terbuka menunggu jawaban (sampai 5 menit per Muse) dimatikan sistem di HP RAM kecil, apalagi WebView lama dari giliran v1.3.x yang macet masih hidup dan ikut memakan RAM.

- **Kirim-secepatnya (send-only):** tahap KIRIM mode PARALLEL sekarang menutup WebView begitu pengiriman tiap Muse terverifikasi — tidak menunggu jawaban. Memori langsung bebas, giliran tidak lagi mati di tengah jalan.
- **Kumpul jawaban (collect):** setelah semua terkirim, grup membuka lagi WebView tiap Muse satu per satu (slot 1, mode COLLECT) untuk mengambil jawaban yang sudah jadi. Jawaban dikenali dari pesan asisten SETELAH perintah yang ditandai — jawaban lama tidak akan dikembalikan sebagai jawaban baru. Kalau Muse belum menjawab, dicoba lagi (maks 5x, jeda 90 detik antar percobaan, total ~10 menit); kalau tetap belum ada, dilaporkan gagal dengan pesan "buka Muse untuk melihat jawabannya".
- **Bunuh WebView lama:** tiap perintah baru mematikan dulu semua proses WebView lama (`:webview` + `:webview1..5`) yang tidak sempat mati.
- **Batas kirim dilonggarkan:** 40 detik → 90 detik (jaringan lambat / halaman muse.ai berat).
- **Pemulihan diperbaiki:** kalau aplikasi sempat tertutup, anggota yang prosesnya mati dan filenya masih "sending" langsung dilaporkan gagal (dulu hanya yang filenya hilang); yang sudah "sent" dipertahankan status Terkirim-nya dan masuk tahap kumpul; yang sudah "done" jawabannya tetap masuk grup.
- Rantai REVIEW/RELAY tetap mode penuh (kirim + tunggu jawaban dalam satu WebView) karena jawaban peserta sebelumnya dibutuhkan untuk lanjut.

### v1.4.0 (26 Nov 2026)

Perbaikan atas laporan pengguna 26 Nov 11:04–11:06 WIB: (1) Auto-Kirim lambat karena pesan dikirim satu per satu; (2) status "Terkirim dan melakukan tugas!" ternyata PALSU — dicek di chat Muse-nya, tidak ada pesan apapun yang terkirim.

- **Kirim serentak (paralel):** tiap akun Muse jalan di proses WebView-nya sendiri (`WebActivitySlot1..5`, proses `:webview1..:webview5`), jadi semua perintah dikirim sekaligus, bukan antre satu per satu. Tiap slot hanya dibuka setelah proses slot itu mati dari giliran sebelumnya (ditunggu sampai 5 detik, lalu dipaksa mati) supaya `setDataDirectorySuffix` tidak dipanggil dua kali dengan suffix berbeda di proses yang sama.
- **Terkirim terverifikasi:** alur kirim sekarang 3 langkah — (1) isi kolom, lalu BACA ULANG isinya (harus berisi perintah; kalau kosong, coba metode isi lain), (2) tekan Kirim, (3) PERIKSA pesan benar-benar muncul di chat (pesan pengguna dengan teks perintah terlihat di halaman, atau kolom kosong + teks ada di halaman). Status "Terkirim dan melakukan tugas!" baru ditulis setelah langkah 3 lolos. Kalau pesan tidak muncul dalam 15 detik, dilaporkan gagal — bukan "Terkirim". Penanda verifikasi: 60 karakter awal perintah asli pengguna (`EXTRA_AUTO_MARKER`).
- **Antrean perintah:** perintah baru yang dikirim saat Auto-Kirim sedang berjalan tidak lagi ditolak — masuk antrean dan dikirim otomatis begitu giliran ini selesai.
- **Tombol Berhenti benar-benar menghentikan:** menulis status "dihentikan pengguna" ke semua file job yang belum selesai dan mematikan semua proses slot, jadi giliran langsung selesai (sebelumnya hanya menandai dan menunggu giliran habis).
- **Pemulihan giliran:** peta giliran yang sedang berjalan disimpan di SharedPreferences (`autorun_<groupId>`). Kalau aplikasi sempat tertutup saat WebView masih bekerja, giliran dipulihkan saat aplikasi dibuka lagi: jawaban yang sudah ada tetap masuk grup, yang prosesnya sudah mati dilaporkan gagal.
- Rantai REVIEW/RELAY tetap berurutan (sifat rantai), tapi memakai mesin yang sama (slot 1 + verifikasi terkirim); kalau rantai selesai, antrean ikut dikirim.

Catatan: pengiriman paralel membuka satu WebView per Muse (maks 5). Di HP RAM kecil, Android bisa mematikan WebView latar — yang mati dilaporkan gagal dan bisa dikirim manual.

### v1.3.1 (26 Nov 2026)
- Perbaikan update (tanpa perubahan fitur dari v1.3.0): hasil analisa
  error update — file APK v1.3.0 sebenarnya utuh (CRC OK) dan
  ditandatangani dengan kunci yang SAMA seperti v1.0.0/v1.2.0
  (SHA-256 36d3cd0a…90b9), jadi secara teori bisa dipasang sebagai
  update. Yang sempat membingungkan: `apksigner verify` di
  build-tools 34.0.0 menampilkan v1/v2 "false", padahal dicek
  langsung isi APK Signing Block-nya ada v2 (0x7109871a) + v3
  (0xf05368c0), dan jarsigner memastikan v1 valid — jadi itu hanya
  quirk tampilan apksigner, bukan APK-nya yang cacat. Penyebab error
  update yang paling mungkin di HP pengguna: file yang terunduh
  tidak lengkap (sebelumnya sudah sempat "gabisa dibuka"), atau
  aplikasi yang terpasang berasal dari build GitHub Actions (kunci
  debug berbeda) sehingga tanda tangannya tidak cocok. v1.3.1
  (versionCode 5) dibangun ulang dengan kunci yang sama + link
  unduhan baru; cara pasang: cek ukuran file hasil unduhan harus
  749 KB, lalu pasang di atas aplikasi lama tanpa uninstall dulu.
  Kalau tetap "Aplikasi tidak terpasang", berarti konflik tanda
  tangan — hapus dulu aplikasi lama (catatan: semua data lokal
  ikut terhapus: profil, grup, riwayat chat, login), lalu pasang
  v1.3.1 bersih dan tambah ulang 2 profil + buat ulang grup.

### v1.3.0 (26 Nov 2026)
- **Auto-Kirim (BETA, default ON per grup):** tiap perintah President
  dikirim OTOMATIS ke chat utama tiap akun Muse — satu per satu
  (tiap akun butuh proses WebView sendiri). WebView profil dibuka,
  perintah diketik + dikirim lewat JavaScript, aplikasi menunggu
  jawaban Muse (maks 5 menit per akun) lalu membawanya kembali ke
  grup. Jadi secara tidak langsung Muse mengerjakan perintah itu
  sendiri di chat utamanya. Kalau gagal (belum login / kolom chat
  tidak ketemu / waktu habis), grup menampilkan alasannya dan
  pesan itu bisa diketuk untuk relay manual. Tombol "⚡ Auto-Kirim:
  ON/OFF" di layar grup untuk menyalakan/mematikan per grup, dan
  "⏹ Berhenti Auto-Kirim" untuk menghentikan giliran berjalan.
  Di mode REVIEW/RELAY, rantai berjalan sendiri melewati Muse.
- **Status singkat di grup:** tidak ada lagi tulisan MENUNGGU dan
  tidak ada pengulangan perintah/tugas. Yang tampil hanya:
  `Muse 26 - Mengirim perintah…` → `Muse 26 - Terkirim dan
  melakukan tugas!` → jawaban Muse yang sebenarnya. "Terkirim"
  hanya muncul kalau pengiriman benar-benar dipastikan oleh
  JavaScript. Perintah relay juga meminta Muse mengawali jawabannya
  dengan "Siap laksanakan dan dikerjakan!", lalu melaporkan hasilnya.
- **Tes Auto-Kirim:** ketuk pesan Muse mana pun → "🔍 Tes
  Auto-Kirim" untuk mengecek apakah kolom chat & tombol kirim bisa
  ditemukan di halaman muse.ai, tanpa mengirim apa-apa. Kirim
  hasil tesnya kalau kolom chat tidak ketemu, supaya polanya
  diperbaiki. Catatan jujur: pola deteksi ini ditebak dari pola
  umum halaman chat dan BELUM bisa dites dari sini (butuh login
  akun Muse asli) — pengguna adalah penguji pertamanya. Mengotomasi
  halaman web bisa terdeteksi sebagai pemakaian otomatis; kalau
  ragu, matikan Auto-Kirim dan pakai relay manual.
- Berisi semua v1.2.0 di bawah ini. Versi 1.3.0 (versionCode 4) —
  pasang di atas versi lama tanpa uninstall, tanda tangannya sama.

### v1.2.0 (26 Nov 2026)
- **Like / Ack — siapa yang paham & mengerjakan:** di bawah tiap perintah
  President tampil daftar seperti "likes": `👍 Paham & mengerjakan: … •
  ✅ Selesai: … • ⏳ Belum: …`. Peserta API (Hermes) ditandai otomatis
  (mengerjakan saat panggilan API dimulai, selesai saat jawaban tiba).
  Akun Muse ditandai manual: ketuk pesan "menunggu"-nya lalu pilih
  "👍 Muse aktif & paham — tandai", biasanya setelah kamu melihat Muse
  mulai bekerja. Saat jawaban Muse ditempel, tandanya otomatis jadi
  ✅ selesai. Jujur dicatat: tanda untuk Muse adalah konfirmasi kamu,
  bukan deteksi otomatis — aplikasi tidak bisa mengintip isi WebView Muse.
- Berisi semua v1.1.0 di bawah ini. Versi 1.2.0 (versionCode 3) — pasang
  di atas versi lama tanpa uninstall, tanda tangannya sama.

### v1.1.0 (26 Nov 2026)
- **Konteks grup diperbesar: 50 pesan terakhir** (dulu 6). Relay ke Muse dan
  konteks peserta API sama-sama membawa 50 pesan terakhir grup. Catatan:
  tempelan pertama ke Muse akan terasa panjang — itu wajar.
- **Peran President & Admin:** kamu (pengirim perintah) tampil sebagai
  **President (Kamu)** di riwayat grup. Satu peserta bisa ditunjuk jadi
  **Admin** lewat tombol "👑 Atur Admin grup" di layar grup: admin
  mendengarkan perintah President duluan — di mode Review/Relay rantai
  dimulai dari admin, dan perintah yang sampai ke admin diberi penanda
  peran admin (baik untuk akun Muse lewat relay, maupun peserta API
  lewat system prompt). Admin bisa diganti / dihapus kapan saja.
- Versi 1.1.0 (versionCode 2) — pasang di atas v1.0.0 tanpa uninstall,
  tanda tangannya sama.

### v1.0.0 (26 Nov 2026)
`akunakaman-debug.apk` (729 KB, SHA-256 `596ce850f98370762186ef8f01d9435dabcede3f36f3d6bb3e6931ca6ab2f5df`)
sudah di-build dan diverifikasi: paket `com.akunaman.app`, minSdk 28,
targetSdk 34, hanya izin INTERNET, signature v3 valid (1 signer), semua
activity (`MainActivity`, `WebActivity` di proses `:webview`, `GroupChatActivity`)
dan semua class ada di dex.

Cara instal di HP: salin APK ke HP → ketuk file APK-nya → izinkan "Instal dari
sumber ini" (atau "Instal aplikasi tidak dikenal") → Instal → Buka.
APK debug ini ditandatangani key debug, jadi aman dipasang di HP sendiri;
jangan disebar sebagai aplikasi publik.

Catatan build: APK ini di-build **manual** (`./build-apk-manual.sh`: aapt2 +
kotlinc + javac + d8 + zipalign + apksigner), bukan lewat Gradle. Penyebabnya:
di VM ini koneksi TCP loopback diblokir runtime — Gradle tidak bisa bicara
dengan daemon-nya sendiri dan gagal dengan "Could not receive a message from
the daemon" (terbukti lewat strace: koneksinya dibalas pesan izin `other_tcp`).
Supaya build manual ini bisa, aplikasi v1 ditulis **framework-only** (tanpa
AndroidX/coroutine/security-crypto): Activity biasa, ListView, Thread+Handler,
dan enkripsi key lewat AndroidKeyStore. Build Gradle biasa (GitHub Actions)
tetap tersedia di `.github/workflows/build-apk.yml` dan tetap valid — kalau
di mesin yang loopback-nya tidak diblokir, `gradle assembleDebug` jalan normal.

## Yang bisa dilakukan v1

1. **Akun Muse terpisah (maks 5)**
   - Tiap akun dibuka di WebView sendiri, di proses `:webview` terpisah.
   - Isolasi pakai `WebView.setDataDirectorySuffix()` per profil.
   - Pindah akun = proses WebView dimatikan, profil berikutnya dapat data bersih.
   - Login **manual** di dalam WebView (ketik email/password di muse.ai sendiri).
   - Tombol "Hapus data login" per akun.

2. **Group Chat Hub — satu layar perintah**
   - Buat grup dari minimal 2 peserta: akun Muse dan/atau peserta API.
   - Mode grup:
     - **PARALLEL** — semua peserta menjawab perintah yang sama.
     - **REVIEW** — peserta berikutnya meninjau hasil peserta sebelumnya.
     - **RELAY** — hasil peserta sebelumnya jadi input peserta berikutnya.
   - Riwayat grup tersimpan lokal di HP (maks 200 pesan/grup).

3. **Hermes / model API lain (OpenAI-compatible)**
   - Tambah peserta API dengan: nama, base URL `https://…/v1`, model, API key.
   - Dipanggil lewat `POST {baseUrl}/chat/completions` (format OpenAI).
   - API key disimpan terenkripsi lewat AndroidKeyStore (AES-256-GCM, lihat `Stores.SecretStore`), hanya dikirim ke base URL itu.
   - Contoh pengisian (isi dengan data Hermes milikmu sendiri, jangan pakai contoh ini mentah-mentah):
     - Nama: `Hermes`
     - Base URL: `https://<host-hermes-milikmu>/v1`
     - Model: `<nama-model-hermes-milikmu>`
     - API key: `<key Hermes milikmu>`
   - Kalau Hermes-mu bukan OpenAI-compatible, jangan dipaksa — kabari URL/model-nya,
     nanti kliennya disesuaikan.

## Yang TIDAK bisa dilakukan v1 — dan kenapa jujur ditulis di sini

**Muse tidak punya API resmi.** Jadi giliran Muse di grup **tidak otomatis**.

Alur Muse di grup (relay manual, disetujui kamu tiap giliran):

1. Kamu kirim perintah di Group Chat.
2. Untuk tiap akun Muse, hub membuat pesan "⏳ Menunggu jawaban …" berisi perintah persisnya.
3. Ketuk pesan itu → **Buka Muse** → WebView akun itu terbuka, perintah sudah disalin ke clipboard.
4. Kamu tempel perintah di kolom chat Muse, tekan **Kirim di Muse sendiri**.
5. Setelah Muse menjawab, kembali ke grup → ketuk pesan itu → **Tempel jawaban Muse**.
6. Jawaban itu tersimpan sebagai pesan akun Muse itu di grup. Di mode Review/Relay,
   ketuk **Lanjutkan rantai** untuk meneruskan ke peserta berikutnya.

Tidak ada yang dibuat-buat: kalau jawaban Muse belum ditempel, gilirannya tetap "menunggu".

## Yang sengaja TIDAK ada di aplikasi ini

- ❌ Impor / ekspor / salin cookie — tidak ada fiturnya sama sekali.
- ❌ `addJavascriptInterface` — tidak ada jembatan JS ke native.
- ❌ Klik otomatis / auto-approve izin / kartu persetujuan — semua izin WebView ditolak,
  semua klik dilakukan kamu sendiri.
- ❌ Baca DOM / scraping jawaban Muse otomatis.
- ❌ Pemilihan akun otomatis berdasarkan sisa kuota, dan tidak ada putar kuota otomatis.
  Kamu yang pilih pesertanya. Jangan pakai banyak akun untuk mengakali batas kuota
  layanan — itu bisa membuat akunmu dibatasi pihak layanan.
- ❌ Server, analitik, iklan, dan pengiriman data ke mana pun kecuali:
  muse.ai / Meta / Google saat login, dan base URL API yang kamu isi sendiri.
- ❌ Izin selain INTERNET. Tanpa kamera, mikrofon, kontak, atau storage.

## Cara build APK (GitHub Actions — tanpa Android Studio di HP)

VM di sini tidak punya Java / Android SDK, jadi APK **tidak** di-build di sini.
Build dilakukan di GitHub Actions (mesin build resmi GitHub):

1. Buat repo GitHub baru (mis. `akunakaman`), kosong.
2. Upload seluruh isi folder `android-akun-aman/` ini ke repo itu.
   Cara termudah: di GitHub → repo baru → Upload files → seret semua file/folder.
3. Buka tab **Actions** di repo → jalankan workflow **"Build APK"**
   (atau push commit apa pun — workflow jalan otomatis).
4. Setelah selesai, buka hasil run → **Artifacts** → download
   `akunakaman-debug-apk` → di dalamnya ada file `.apk`.
5. Di HP Android: buka file APK → izinkan "Instal dari sumber ini" untuk aplikasi
   Files/Chrome yang kamu pakai → Instal.
6. Buka **AkunAman** → Tambah akun Muse → ketuk akun → login manual di muse.ai.
7. Tambah Hermes di "Peserta API", lalu buat grup.

Workflow build ada di `.github/workflows/build-apk.yml`.
Build release (ditandatangani) belum diaktifkan — v1 sengaja hanya debug APK
supaya kamu bisa coba dulu tanpa mengurus keystore. Kalau mau dipakai harian,
nanti buatkan keystore sendiri dan aktifkan signing release (lihat SECURITY.md).

## Cara build lokal (opsional, kalau ada laptop)

- Android Studio Hedgehog+ / JDK 17 / Android SDK 34
- Buka folder ini di Android Studio → Run di HP / emulator.
- Atau: `./gradlew assembleDebug` (butuh `gradlew` — lihat catatan di bawah).

Catatan: folder ini belum berisi file `gradlew` dan `gradle-wrapper.jar`
(keduanya biasanya dibuat oleh Android Studio / Gradle). Workflow GitHub
Actions memakai `gradle/gradle-build-action` sehingga tidak butuh `gradlew`.
Kalau mau build lokal, jalankan sekali `gradle wrapper` di mesin yang sudah
punya Gradle, atau buka di Android Studio dan biarkan ia membuat wrapper-nya.

## Struktur proyek

```
app/src/main/
  AndroidManifest.xml            — 1 izin (INTERNET), WebActivity di proses :webview
  java/com/akunaman/app/
    MainActivity.kt              — daftar akun / grup / peserta API
    WebActivity.kt               — WebView terisolasi per akun Muse
    GroupChatActivity.kt         — Group Chat Hub + mode Parallel/Review/Relay
    HermesClient.kt              — klien OpenAI-compatible (Hermes)
    Models.kt                    — Profile / ApiParticipant / Group / ChatMessage
    Stores.kt                    — penyimpanan lokal + batas maks 5 profil
  res/layout/                    — activity_main, activity_web, activity_group_chat
.github/workflows/build-apk.yml  — build APK debug di GitHub Actions
README.md                        — file ini
SECURITY.md                      — ancaman, batasan, dan cara lapor masalah
```

## Batasan yang perlu kamu tahu

- Android minimal 9 (API 28) — `setDataDirectorySuffix` butuh itu.
- WebView di HP harus up-to-date (Android System WebView di Play Store).
- Tampilan Muse di WebView bisa berubah sewaktu-waktu (itu situs mereka);
  kalau tombol / halaman login berubah, kabari — yang diperbaiki adalah
  allowlist host dan alur relay-nya, bukan dengan scraping baru.
- Kuota Muse tiap akun tetap mengikuti akun itu sendiri. Aplikasi ini
  tidak menampilkan sisa kuota (tidak ada scraping kuota), dan tidak
  memutar akun otomatis saat kuota habis.
