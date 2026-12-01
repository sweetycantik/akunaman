package com.akunaman.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import android.app.AlertDialog

/**
 * Layar utama: daftar akun Muse (maks 5), daftar grup, daftar
 * peserta API (mis. Hermes).
 *
 * Semua login Muse dilakukan manual di WebView masing-masing akun.
 * Aplikasi ini tidak pernah meminta password / cookie pengguna.
 */
class MainActivity : Activity() {

    private lateinit var profilesBox: LinearLayout
    private lateinit var groupsBox: LinearLayout
    private lateinit var apiBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        profilesBox = findViewById(R.id.profilesBox)
        groupsBox = findViewById(R.id.groupsBox)
        apiBox = findViewById(R.id.apiBox)

        findViewById<Button>(R.id.addProfileButton).setOnClickListener { showAddProfileDialog() }
        findViewById<Button>(R.id.addGroupButton).setOnClickListener { showAddGroupDialog() }
        findViewById<Button>(R.id.addApiButton).setOnClickListener { showAddApiDialog() }
        findViewById<TextView>(R.id.safetyNote).text =
            "Aman dari nol: login manual di WebView tiap akun, tanpa impor cookie, " +
            "tanpa salin cookie, tanpa klik otomatis / auto-approve, tanpa server. " +
            "Data hanya di HP ini. Muse tidak punya API resmi — di grup, giliran Muse " +
            "dijawab lewat relay manual (kamu yang kirim di Muse, lalu tempel jawabannya). " +
            "Hermes / model API lain dijawab otomatis lewat API key milikmu sendiri."
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun refreshAll() {
        profilesBox.removeAllViews()
        val profiles = Stores.listProfiles(this)
        if (profiles.isEmpty()) {
            profilesBox.addView(makeNote("Belum ada akun. Tambah akun, lalu ketuk untuk login manual di Muse."))
        }
        profiles.forEach { p ->
            profilesBox.addView(makeRow(p.name, "Buka", "Hapus data", "Hapus akun",
                onOpen = {
                    val i = Intent(this, WebActivity::class.java).apply {
                        putExtra(WebActivity.EXTRA_PROFILE_ID, p.id)
                        putExtra(WebActivity.EXTRA_PROFILE_NAME, p.name)
                    }
                    startActivity(i)
                },
                onSecond = {
                    Stores.deleteProfileWebData(this, p)
                    Toast.makeText(this, "Data login ${p.name} dihapus", Toast.LENGTH_SHORT).show()
                },
                onThird = {
                    AlertDialog.Builder(this)
                        .setTitle("Hapus ${p.name}?")
                        .setMessage("Akun dihapus dari aplikasi dan data login WebView-nya ikut dihapus.")
                        .setPositiveButton("Hapus") { _, _ ->
                            Stores.deleteProfile(this, p.id)
                            refreshAll()
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            ))
        }

        groupsBox.removeAllViews()
        val groups = Stores.listGroups(this)
        if (groups.isEmpty()) {
            groupsBox.addView(makeNote("Belum ada grup. Buat grup dari minimal 2 peserta (Muse dan/atau Hermes/API)."))
        }
        groups.forEach { g ->
            groupsBox.addView(makeRow("${g.name} • ${g.mode.name}", "Buka grup", "Hapus grup", null,
                onOpen = {
                    val i = Intent(this, GroupChatActivity::class.java).apply {
                        putExtra("group_id", g.id)
                    }
                    startActivity(i)
                },
                onSecond = {
                    Stores.deleteGroup(this, g.id)
                    refreshAll()
                },
                onThird = null
            ))
        }

        apiBox.removeAllViews()
        val apis = Stores.listApiParticipants(this)
        if (apis.isEmpty()) {
            apiBox.addView(makeNote("Belum ada peserta API. Tambah Hermes (atau model OpenAI-compatible lain) dengan base URL + model + API key milikmu."))
        }
        apis.forEach { a ->
            apiBox.addView(makeRow("${a.name} • ${a.model}", "—", "Hapus", null,
                onOpen = {},
                onSecond = {
                    Stores.deleteApiParticipant(this, a.id)
                    refreshAll()
                },
                onThird = null
            ))
        }
    }

    private fun makeNote(text: String): View =
        TextView(this).apply {
            this.text = text
            setPadding(8, 8, 8, 8)
        }

    private fun makeRow(
        title: String,
        openLabel: String,
        secondLabel: String,
        thirdLabel: String?,
        onOpen: () -> Unit,
        onSecond: () -> Unit,
        onThird: (() -> Unit)?
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 12, 8, 12)
        }
        row.addView(TextView(this).apply { text = title; textSize = 16f })
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(Button(this).apply { text = openLabel; setOnClickListener { onOpen() } })
        btnRow.addView(Button(this).apply { text = secondLabel; setOnClickListener { onSecond() } })
        if (thirdLabel != null && onThird != null) {
            btnRow.addView(Button(this).apply { text = thirdLabel; setOnClickListener { onThird() } })
        }
        row.addView(btnRow)
        return row
    }

    private fun showAddProfileDialog() {
        val edit = EditText(this).apply { hint = "Nama akun, mis. Muse Kerja" }
        AlertDialog.Builder(this)
            .setTitle("Tambah akun Muse")
            .setMessage("Maks ${Stores.MAX_PROFILES} akun. Login dilakukan manual di WebView setelah akun dibuat.")
            .setView(edit)
            .setPositiveButton("Tambah") { _, _ ->
                val r = Stores.addProfile(this, edit.text.toString())
                if (r.isSuccess) refreshAll()
                else Toast.makeText(this, r.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAddApiDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 16, 32, 16) }
        val nameE = EditText(this).apply { hint = "Nama, mis. Hermes" }
        val urlE = EditText(this).apply { hint = "Base URL https://…/v1" }
        val modelE = EditText(this).apply { hint = "Model, mis. hermes-3-llama-3.1-8b" }
        val keyE = EditText(this).apply { hint = "API key (disimpan terenkripsi di HP)" }
        layout.addView(nameE); layout.addView(urlE); layout.addView(modelE); layout.addView(keyE)
        AlertDialog.Builder(this)
            .setTitle("Tambah peserta API")
            .setMessage("Untuk Hermes / model OpenAI-compatible. Key hanya dikirim ke URL itu, tidak pernah ke server lain.")
            .setView(layout)
            .setPositiveButton("Simpan") { _, _ ->
                val r = Stores.addApiParticipant(this, nameE.text.toString(), urlE.text.toString(), modelE.text.toString(), keyE.text.toString())
                if (r.isSuccess) refreshAll()
                else Toast.makeText(this, r.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAddGroupDialog() {
        val profiles = Stores.listProfiles(this)
        val apis = Stores.listApiParticipants(this)
        val names = mutableListOf<String>()
        val ids = mutableListOf<String>()
        profiles.forEach { names.add("Muse: ${it.name}"); ids.add("muse:${it.id}") }
        apis.forEach { names.add("API: ${it.name}"); ids.add("api:${it.id}") }
        if (ids.size < 2) {
            Toast.makeText(this, "Butuh minimal 2 peserta dulu (akun Muse dan/atau API)", Toast.LENGTH_LONG).show()
            return
        }
        val checked = BooleanArray(ids.size) { false }
        val nameEdit = EditText(this).apply { hint = "Nama grup, mis. Tim Riset" }
        AlertDialog.Builder(this)
            .setTitle("Buat grup — pilih peserta")
            .setView(nameEdit)
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Lanjut: pilih mode") { _, _ ->
                val chosen = ids.filterIndexed { i, _ -> checked[i] }
                if (chosen.size < 2) {
                    Toast.makeText(this, "Pilih minimal 2 peserta", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                showModeDialog(nameEdit.text.toString(), chosen)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showModeDialog(groupName: String, memberIds: List<String>) {
        val modes = arrayOf("PARALLEL — semua menjawab perintah yang sama", "REVIEW — peserta berikutnya meninjau hasil sebelumnya", "RELAY — hasil sebelumnya jadi input berikutnya")
        AlertDialog.Builder(this)
            .setTitle("Mode grup")
            .setItems(modes) { _, which ->
                val mode = when (which) {
                    1 -> GroupMode.REVIEW
                    2 -> GroupMode.RELAY
                    else -> GroupMode.PARALLEL
                }
                val r = Stores.addGroup(this, groupName, mode, memberIds)
                if (r.isSuccess) refreshAll()
                else Toast.makeText(this, r.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
            }
            .show()
    }
}
