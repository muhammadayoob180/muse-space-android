package com.musespace.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: AccountAdapter
    private lateinit var storeData: MuseStoreData
    private lateinit var ipStatusText: TextView
    private lateinit var ipStatusDot: View
    private lateinit var statsReadyText: TextView
    private lateinit var statsBusyText: TextView
    private lateinit var statsLimitText: TextView

    private var activeFilter: String = "all"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Ensure clean safe-area padding on all phones (notch / gesture bar)
        val root = findViewById<View>(R.id.mainRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        ipStatusText = findViewById(R.id.ipBannerText)
        ipStatusDot = findViewById(R.id.ipBannerDot)
        statsReadyText = findViewById(R.id.statReady)
        statsBusyText = findViewById(R.id.statBusy)
        statsLimitText = findViewById(R.id.statLimit)

        storeData = MuseStore.load(this)

        adapter = AccountAdapter(
            items = emptyList(),
            onOpen = { acc -> SlotLauncher.openSlot(this, acc.slot) },
            onEdit = { acc -> showEditAccountDialog(acc) }
        )

        val recycler = findViewById<RecyclerView>(R.id.accountsRecycler)
        recycler.layoutManager = GridLayoutManager(this, 2)
        recycler.adapter = adapter

        findViewById<View>(R.id.ipBannerCard).setOnClickListener { runIpCheck(true) }
        findViewById<View>(R.id.filterAll).setOnClickListener { setFilter("all") }
        findViewById<View>(R.id.filterReady).setOnClickListener { setFilter(AccountSlot.STATUS_READY) }
        findViewById<View>(R.id.filterBusy).setOnClickListener { setFilter(AccountSlot.STATUS_BUSY) }
        findViewById<View>(R.id.filterLimit).setOnClickListener { setFilter(AccountSlot.STATUS_LIMIT) }

        findViewById<View>(R.id.btnManagePrompts).setOnClickListener { showPromptsManager() }
        findViewById<View>(R.id.btnVpnHelp).setOnClickListener { showVpnHelpDialog() }
        findViewById<View>(R.id.btnBackup).setOnClickListener { showBackupDialog() }

        renderAll()
        runIpCheck(false)
    }

    override fun onResume() {
        super.onResume()
        storeData = MuseStore.load(this)
        renderAll()
    }

    private fun setFilter(filter: String) {
        activeFilter = filter
        renderAll()
    }

    private fun renderAll() {
        val all = storeData.accounts
        val readyCount = all.count { it.status == AccountSlot.STATUS_READY }
        val busyCount = all.count { it.status == AccountSlot.STATUS_BUSY }
        val limitCount = all.count { it.status == AccountSlot.STATUS_LIMIT }

        statsReadyText.text = "$readyCount Ready"
        statsBusyText.text = "$busyCount Busy"
        statsLimitText.text = "$limitCount Limit"

        val filtered = if (activeFilter == "all") all else all.filter { it.status == activeFilter }
        adapter.update(filtered)

        updateFilterChips()

        if (storeData.lastIpSummary.isNotBlank()) {
            ipStatusText.text = storeData.lastIpSummary
            val isUs = storeData.lastIpCountry.equals("US", ignoreCase = true)
            ipStatusDot.background.mutate().setTint(Color.parseColor(if (isUs) "#10B981" else "#F59E0B"))
        }
    }

    private fun updateFilterChips() {
        val mapping = listOf(
            R.id.filterAll to "all",
            R.id.filterReady to AccountSlot.STATUS_READY,
            R.id.filterBusy to AccountSlot.STATUS_BUSY,
            R.id.filterLimit to AccountSlot.STATUS_LIMIT
        )
        mapping.forEach { (id, key) ->
            val tv = findViewById<TextView>(id)
            val selected = activeFilter == key
            tv.setBackgroundResource(if (selected) R.drawable.bg_pill_active else R.drawable.bg_pill_3d)
            tv.setTextColor(Color.parseColor(if (selected) "#FFFFFF" else "#9AA5C2"))
        }
    }

    private fun runIpCheck(showToast: Boolean) {
        ipStatusText.text = "Checking VPN IP…"
        lifecycleScope.launch {
            val res = IpChecker.check()
            if (res.ok) {
                storeData = MuseStore.load(this@MainActivity)
                storeData.lastIpSummary = res.shortLabel()
                storeData.lastIpCountry = res.country
                storeData.lastIpCheckedMs = System.currentTimeMillis()
                MuseStore.save(this@MainActivity, storeData)

                ipStatusText.text = if (res.isUs) {
                    "USA Active · ${res.city} (${res.ip})"
                } else {
                    "Non-US (${res.country}) · Enable USA VPN!"
                }
                ipStatusDot.background.mutate().setTint(
                    Color.parseColor(if (res.isUs) "#10B981" else "#F59E0B")
                )
                if (showToast) {
                    Toast.makeText(
                        this@MainActivity,
                        if (res.isUs) "US IP verified! Ready for videos." else "Current country: ${res.country}. Switch VPN to USA.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                ipStatusText.text = "IP check failed — tap Check"
                ipStatusDot.background.mutate().setTint(Color.parseColor("#EF4444"))
                if (showToast) {
                    Toast.makeText(this@MainActivity, "Error: ${res.error}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showEditAccountDialog(account: AccountSlot) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_edit_account, null)
        val nameEt = view.findViewById<EditText>(R.id.editAccName)
        val urlEt = view.findViewById<EditText>(R.id.editAccUrl)
        val noteEt = view.findViewById<EditText>(R.id.editAccNote)
        val statusSpinner = view.findViewById<Spinner>(R.id.editAccStatus)
        val tzSpinner = view.findViewById<Spinner>(R.id.editAccTimezone)

        nameEt.setText(account.name)
        urlEt.setText(account.url)
        noteEt.setText(account.note)

        val statusOptions = listOf("Ready", "Busy", "Limit Hit")
        val statusKeys = listOf(AccountSlot.STATUS_READY, AccountSlot.STATUS_BUSY, AccountSlot.STATUS_LIMIT)
        statusSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, statusOptions)
        statusSpinner.setSelection(statusKeys.indexOf(account.status).coerceAtLeast(0))

        val tzLabels = AccountSlot.US_TIMEZONES.map { it.second }
        val tzKeys = AccountSlot.US_TIMEZONES.map { it.first }
        tzSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, tzLabels)
        tzSpinner.setSelection(tzKeys.indexOf(account.timezone).coerceAtLeast(0))

        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Edit Slot %02d".format(account.slot))
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                storeData = MuseStore.load(this)
                storeData.accounts.find { it.slot == account.slot }?.apply {
                    name = nameEt.text.toString().trim().ifBlank { "Muse %02d".format(slot) }
                    url = urlEt.text.toString().trim().ifBlank { "https://muse.ai" }
                    note = noteEt.text.toString().trim()
                    status = statusKeys[statusSpinner.selectedItemPosition]
                    timezone = tzKeys[tzSpinner.selectedItemPosition]
                }
                MuseStore.save(this, storeData)
                renderAll()
                Toast.makeText(this, "Saved slot %02d".format(account.slot), Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Open") { _, _ ->
                SlotLauncher.openSlot(this, account.slot)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPromptsManager() {
        storeData = MuseStore.load(this)
        val titles = storeData.prompts.map { it.title }.toTypedArray()
        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Quick Video Prompts")
            .setItems(titles) { _, which ->
                val p = storeData.prompts[which]
                showEditPromptDialog(p)
            }
            .setPositiveButton("+ Add Prompt") { _, _ ->
                showEditPromptDialog(null)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showEditPromptDialog(existing: QuickPrompt?) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_edit_prompt, null)
        val titleEt = view.findViewById<EditText>(R.id.editPromptTitle)
        val textEt = view.findViewById<EditText>(R.id.editPromptText)
        titleEt.setText(existing?.title ?: "")
        textEt.setText(existing?.text ?: "")

        val builder = AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle(if (existing == null) "New Quick Prompt" else "Edit Prompt")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val t = titleEt.text.toString().trim()
                val body = textEt.text.toString().trim()
                if (t.isNotBlank() && body.isNotBlank()) {
                    storeData = MuseStore.load(this)
                    if (existing == null) {
                        storeData.prompts.add(QuickPrompt("qp-${UUID.randomUUID()}", t, body))
                    } else {
                        storeData.prompts.find { it.id == existing.id }?.apply {
                            title = t
                            text = body
                        }
                    }
                    MuseStore.save(this, storeData)
                    Toast.makeText(this, "Prompt saved", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)

        if (existing != null) {
            builder.setNeutralButton("Delete") { _, _ ->
                storeData = MuseStore.load(this)
                storeData.prompts.removeAll { it.id == existing.id }
                MuseStore.save(this, storeData)
                Toast.makeText(this, "Prompt deleted", Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun showVpnHelpDialog() {
        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("USA VPN Split-Tunnel Setup")
            .setMessage(
                "To keep WhatsApp, YouTube, and local apps on your normal IP while running ONLY Muse Space on USA VPN:\n\n" +
                    "1. Open your mobile VPN app (Proton, Windscribe, Surfshark, or WireGuard).\n" +
                    "2. Go to Settings → Split Tunneling.\n" +
                    "3. Choose \"Include only selected apps\" and pick Muse Space.\n" +
                    "4. Connect to a USA server.\n" +
                    "5. Tap Check on the top IP card to verify it shows USA Active."
            )
            .setPositiveButton("Check IP Now") { _, _ -> runIpCheck(true) }
            .setNegativeButton("Got It", null)
            .show()
    }

    private fun showBackupDialog() {
        val options = arrayOf("Copy Backup JSON to Clipboard", "Restore Backup from Clipboard")
        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Backup & Restore")
            .setItems(options) { _, which ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                if (which == 0) {
                    val json = MuseStore.exportJson(this)
                    cb.setPrimaryClip(ClipData.newPlainText("MuseSpace Backup", json))
                    Toast.makeText(this, "Backup copied to clipboard!", Toast.LENGTH_SHORT).show()
                } else {
                    val text = cb.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                    if (MuseStore.importJson(this, text)) {
                        storeData = MuseStore.load(this)
                        renderAll()
                        Toast.makeText(this, "Backup restored!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Clipboard does not contain valid Muse Space JSON.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
