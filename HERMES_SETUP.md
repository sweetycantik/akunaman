# Hermes — di Aplikasi & di GitHub Actions (tanpa server / VPS)

Pengguna menegaskan 1 Des 2026: **tidak pakai Hermes AI di server atau VPS**.
Kedua jalur di bawah langsung memanggil API Hermes OpenAI-compatible
dari luar, tanpa server perantara.

## Provider yang dipilih: OpenRouter — Hermes 3 gratis

- Base URL: `https://openrouter.ai/api/v1`
- Model: `nousresearch/hermes-3-llama-3.1-405b:free` — $0, konteks 131K
- Key: buat gratis di https://openrouter.ai/keys (Sign in, tanpa kartu kredit),
  key diawali `sk-or-v1-...`
- Alternatif berbayar / lain tetap bisa: ganti saja base URL + model,
  selama OpenAI-compatible (`POST /chat/completions`).

## 1. Hermes di aplikasi AkunAman (sudah jadi, tinggal isi)

Sudah ada di kode: `HermesClient.kt` (`POST {baseUrl}/chat/completions`),
`MainActivity` (tombol Tambah peserta API), `GroupChatActivity`
(peserta API dijawab otomatis, konteks 50 pesan terakhir).

Langkah di HP (butuh APK v1.4.2 terpasang):
1. Buka AkunAman → **Tambah peserta API**
2. Isi:
   - Nama: `Hermes`
   - Base URL: `https://openrouter.ai/api/v1`
   - Model: `nousresearch/hermes-3-llama-3.1-405b:free`
   - API key: key OpenRouter kamu (tersimpan terenkripsi di HP via AndroidKeyStore,
     hanya dikirim ke base URL itu)
3. Buat grup, pilih Hermes sebagai peserta (minimal 2 peserta).
   Mode PARALLEL / REVIEW / RELAY semua bisa pakai Hermes.
4. Kirim perintah di grup — Hermes jawab otomatis.

Tes dari laptop/VM (tanpa HP, key lewat env saja, jangan ditulis di file):
```
HERMES_API_KEY=sk-or-v1-... python3 test_hermes.py
```

Catatan: Muse tetap tidak punya API resmi, jadi giliran Muse
tetap relay manual / Auto-Kirim lewat WebView, bukan lewat Hermes.

## 2. Hermes di GitHub Actions (file sudah dibuat)

File: `.github/workflows/hermes-review.yml`
Repo: https://github.com/sweetycantik/akunakaman (dibuat saat instalasi)
Jalan di: tiap PR ke `main`, tiap push ke `main`, atau manual
(`workflow_dispatch`). Tanpa VPS — runner GitHub yang memanggil API Hermes.

Yang dilakukan:
1. Build APK dulu (`assembleDebug`, Gradle 8.7, JDK 17).
2. Ambil git diff (dibatasi 12.000 karakter).
3. Minta Hermes: review + changelog singkat Bahasa Indonesia.
4. Simpan `hermes-review.md` sebagai artifact, dan tempel
   sebagai komentar kalau ini PR.

### Secrets yang wajib diisi (sekali saja)

Repo GitHub → **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Nilai |
|---|---|
| `HERMES_API_KEY` | key OpenRouter kamu (`sk-or-v1-...`, jangan kirim lewat chat, jangan commit) |
| `HERMES_BASE_URL` | *(opsional, default `https://openrouter.ai/api/v1`)* |
| `HERMES_MODEL` | *(opsional, default `nousresearch/hermes-3-llama-3.1-405b:free`)* |

Kalau `HERMES_API_KEY` belum diisi, workflow **tidak gagal**: build tetap
jalan, review dilewati dengan warning. Begitu Secret diisi,
review jalan otomatis di PR/push berikutnya — jalankan manual sekali
dari tab Actions → Hermes Review → Run workflow untuk verifikasi.

### Yang masih harus dilakukan pengguna (hanya ini yang tidak bisa Muse lakukan sendiri)

1. **Buat key OpenRouter** — login di https://openrouter.ai/keys
   (pakai Google sweetyjelek57@gmail.com), Create Key, beri nama `AkunAman`.
   Ini akun + key milik pengguna, Muse tidak bisa membuatnya atas nama pengguna
   tanpa login itu.
2. **Isi key itu di 2 tempat** (jangan kirim key lewat chat):
   - Di HP: AkunAman → Tambah peserta API (lihat langkah 1 di atas)
   - Di GitHub: repo akunaman → Settings → Secrets → `HERMES_API_KEY`
3. **Pasang APK v1.4.2** di HP kalau belum, lalu tes kirim 1 perintah
   di grup yang ada Hermes-nya.
