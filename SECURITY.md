# SECURITY — AkunAman v1

## Model ancaman

Aplikasi ini memegang sesi login beberapa akun AI milik pengguna.
Risiko terbesarnya bukan "orang lain membobol server" (tidak ada server),
melainkan:

1. **Pencurian sesi** — kalau aplikasi menyalin / mengekspor cookie, siapa
   pun yang mendapat salinan itu bisa masuk sebagai pengguna.
   → Di v1 ini **tidak ada** fitur impor/ekspor/salin cookie sama sekali.
2. **Klik yang tidak disetujui** — kalau aplikasi bisa mengklik sendiri
   tombol "Izinkan / Approve / Bayar / Hapus" di dalam WebView.
   → Tidak ada auto-click. Semua izin WebView ditolak (`onPermissionRequest`
   selalu `deny()`). Semua persetujuan dilakukan pengguna di layar Muse.
3. **Kunci API bocor** — API key Hermes hanya berguna kalau jatuh ke
   tangan yang salah.
   → Disimpan di `EncryptedSharedPreferences` (AES256-GCM), hanya dikirim
   sebagai header `Authorization: Bearer …` ke base URL yang pengguna isi.
   Tidak pernah ditulis ke log, tidak pernah masuk ke riwayat chat.
4. **Phishing lewat link di WebView** — link di dalam chat Muse bisa
   mengarah ke situs lain dan tetap memakai sesi yang sama.
   → `WebViewClient.shouldOverrideUrlLoading` hanya mengizinkan host:
   `muse.ai`, `*.muse.ai`, `*.meta.com`, `accounts.google.com`,
   `*.google.com`, `*.gstatic.com`, `*.googleusercontent.com`.
   Host lain dibuka di browser luar. SSL error selalu dibatalkan
   (`onReceivedSslError` → `cancel()`), tidak pernah "lanjutkan saja".
5. **Data keluar HP** — selain login ke muse.ai/Meta/Google dan panggilan
   API ke base URL yang pengguna isi, aplikasi tidak memanggil host lain.
   Tidak ada analitik, iklan, atau crash reporting.

## Yang masih perlu diwaspadai pengguna

- **Jangan pernah menempel cookie / token Muse ke aplikasi apa pun**,
  termasuk aplikasi ini (tidak ada kolomnya — kalau ada yang memintanya,
  itu bukan aplikasi ini).
- **Jangan bagikan APK debug ke orang lain.** APK debug v1 tidak
  ditandatangani dengan keystore pribadi. Untuk pemakaian harian, build
  release dengan keystore sendiri dan jangan bagikan keystore / password-nya.
- **Jangan pakai banyak akun untuk mengakali batas kuota.** Aplikasi ini
  membatasi 5 profil dan tidak memutar kuota otomatis, tapi keputusan
  akhirnya tetap di pengguna dan di aturan layanan Muse/Hermes.
  Pelanggaran aturan layanan bisa membuat akun dibatasi.
- **API key Hermes**: kalau key itu juga dipakai di tempat lain, buat key
  terpisah untuk aplikasi ini supaya bisa dicabut sendiri kalau perlu.

## Cara lapor masalah keamanan

Jangan laporkan lewat chat grup / screenshot publik. Tulis ke Sweety
(pemilik proyek) dengan: versi aplikasi, langkah yang dilakukan, dan
apa yang terjadi — tanpa menyertakan password, cookie, atau API key.
