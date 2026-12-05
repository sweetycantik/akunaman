package com.akunaman.app

import java.net.InetAddress
import java.net.URL

/**
 * Validasi keamanan untuk base URL peserta API (mis. Hermes).
 *
 * Menutup temuan Strix VULN-0001 (SSRF via User-Configured API Base URL,
 * MEDIUM, CVSS 4.2, CWE-918) — scan 5 Des 2026, run #5.
 *
 * Masalah: dulu satu-satunya validasi adalah URL harus diawali
 * "https://". Akibatnya URL ke localhost, alamat privat (RFC 1918),
 * link-local, atau endpoint metadata cloud (169.254.169.254) lolos,
 * dan API key pengguna ikut terkirim ke alamat itu lewat header
 * Authorization di HermesClient.chat().
 *
 * Perbaikan (sesuai remediasi Strix):
 * - Wajib https.
 * - Tolak hostname metadata cloud yang dikenal.
 * - Tolak IP literal yang loopback / privat (RFC 1918) / link-local.
 * - Di thread latar, resolve hostname lewat DNS dan tolak bila ada
 *   alamat hasil resolve yang loopback / privat / link-local
 *   (menangkap DNS yang mengarah ke IP privat).
 *
 * Catatan: endpoint API lokal/privat kini sengaja diblokir. API publik
 * (OpenRouter, OpenAI, Anthropic, dsb.) tetap lolos karena hostname-nya
 * resolve ke IP publik.
 */
object UrlSafety {

    /** Hostname endpoint metadata cloud yang dikenal — selalu ditolak. */
    private val METADATA_HOSTNAMES = setOf(
        "metadata.google.internal",
        "metadata",
        "instance-data",
        "instance-data-compute"
    )

    /** IP metadata cloud yang dikenal — selalu ditolak. */
    private val METADATA_IPS = setOf(
        "169.254.169.254"
    )

    /**
     * Validasi sinkron, TANPA DNS — aman dipanggil dari thread mana pun
     * (termasuk UI thread saat menyimpan peserta API).
     * Memeriksa: skema https, host ada, bukan hostname metadata,
     * dan bukan IP literal yang loopback / privat / link-local.
     * Mengembalikan Result.failure dengan pesan (Indonesia) bila ditolak.
     */
    fun validateApiBaseUrl(rawUrl: String): Result<Unit> {
        val url = rawUrl.trim()
        if (!url.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Base URL harus https://"))
        }
        val host = parseHost(url)
            ?: return Result.failure(IllegalArgumentException("Base URL tidak valid: tidak ada hostname"))
        if (host in METADATA_HOSTNAMES || host in METADATA_IPS) {
            return Result.failure(IllegalArgumentException("Base URL ditolak: endpoint metadata cloud tidak diizinkan"))
        }
        val literal = parseLiteralIp(host)
        if (literal != null && isBlockedAddress(literal)) {
            return Result.failure(IllegalArgumentException("Base URL ditolak: alamat lokal/privat tidak diizinkan ($host)"))
        }
        return Result.success(Unit)
    }

    /**
     * Validasi LENGKAP termasuk DNS — HANYA dari thread latar
     * (HermesClient.chat sudah berjalan di thread latar).
     * Selain semua cek validateApiBaseUrl, resolve hostname lewat DNS
     * dan tolak bila ADA SATU alamat hasil resolve yang loopback /
     * privat / link-local (menangkap DNS yang mengarah ke IP privat).
     * DNS yang gagal dianggap tidak lolos (fail closed): request
     * memang tidak akan bisa jalan tanpa DNS.
     */
    fun validateApiBaseUrlWithDns(rawUrl: String): Result<Unit> {
        validateApiBaseUrl(rawUrl).onFailure { return Result.failure(it) }
        val host = parseHost(rawUrl.trim())
            ?: return Result.failure(IllegalArgumentException("Base URL tidak valid: tidak ada hostname"))
        val addrs = runCatching { InetAddress.getAllByName(host) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Base URL tidak bisa diverifikasi: hostname tidak dikenal ($host)"))
        val blocked = addrs.firstOrNull { isBlockedAddress(it) }
        if (blocked != null) {
            return Result.failure(
                IllegalArgumentException("Base URL ditolak: $host mengarah ke alamat lokal/privat (${blocked.hostAddress})")
            )
        }
        return Result.success(Unit)
    }

    /** Ambil hostname (lowercase) dari URL, atau null bila URL tidak valid. */
    private fun parseHost(url: String): String? {
        val host = runCatching { URL(url).host }.getOrNull()?.trim()?.lowercase()
        return if (host.isNullOrEmpty()) null else host
    }

    /**
     * Parse host sebagai IP literal (tanpa DNS). Null bila bukan IP
     * literal yang valid. Hanya menerima IPv4 4-oktet (0-255) dan
     * IPv6 (hex/colon) — bentuk lain diserahkan ke cek DNS.
     */
    private fun parseLiteralIp(host: String): InetAddress? {
        val parts = host.split('.')
        val isV4 = parts.size == 4 && parts.all { p ->
            p.isNotEmpty() && p.all { it.isDigit() } && p.toIntOrNull()?.let { it in 0..255 } == true
        }
        val isV6 = ':' in host && host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        if (!isV4 && !isV6) return null
        return runCatching { InetAddress.getByName(host) }.getOrNull()
    }

    /**
     * True bila alamat termasuk yang dilarang Strix: loopback
     * (127.0.0.0/8, ::1), privat RFC 1918 (10/8, 172.16/12, 192.168/16),
     * link-local (169.254/16, fe80::/10), atau IP metadata cloud.
     */
    private fun isBlockedAddress(addr: InetAddress): Boolean {
        val ip = addr.hostAddress?.lowercase() ?: return false
        if (ip in METADATA_IPS) return true
        return addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress
    }
}
