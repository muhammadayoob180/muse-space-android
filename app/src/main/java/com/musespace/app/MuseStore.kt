package com.musespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AccountSlot(
    val slot: Int,
    var name: String,
    var url: String = "https://muse.ai",
    var status: String = STATUS_READY, // ready, busy, limit
    var note: String = "",
    var tag: String = "usa, video",
    var timezone: String = "America/New_York",
    var colorHex: String = "#6366F1",
    var lastOpenedMs: Long = 0L
) {
    companion object {
        const val STATUS_READY = "ready"
        const val STATUS_BUSY = "busy"
        const val STATUS_LIMIT = "limit"

        val PALETTE = listOf(
            "#6366F1", "#8B5CF6", "#EC4899", "#F43F5E",
            "#F59E0B", "#10B981", "#14B8A6", "#06B6D4",
            "#3B82F6", "#6366F1", "#A855F7", "#22C55E"
        )

        val US_TIMEZONES = listOf(
            "America/New_York" to "US East · New York (ET)",
            "America/Chicago" to "US Central · Chicago (CT)",
            "America/Denver" to "US Mountain · Denver (MT)",
            "America/Los_Angeles" to "US West · Los Angeles (PT)"
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("slot", slot)
        put("name", name)
        put("url", url)
        put("status", status)
        put("note", note)
        put("tag", tag)
        put("timezone", timezone)
        put("colorHex", colorHex)
        put("lastOpenedMs", lastOpenedMs)
    }

    fun statusLabel(): String = when (status) {
        STATUS_BUSY -> "Busy"
        STATUS_LIMIT -> "Limit Hit"
        else -> "Ready"
    }

    fun timezoneShort(): String = when (timezone) {
        "America/Chicago" -> "US Central"
        "America/Denver" -> "US Mountain"
        "America/Los_Angeles" -> "US West"
        else -> "US East"
    }
}

data class QuickPrompt(
    val id: String,
    var title: String,
    var text: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("text", text)
    }
}

data class MuseStoreData(
    val accounts: MutableList<AccountSlot>,
    val prompts: MutableList<QuickPrompt>,
    var lastIpSummary: String = "",
    var lastIpCountry: String = "",
    var lastIpCheckedMs: Long = 0L
)

/**
 * Multi-process safe atomic JSON store inside app-private filesDir.
 * Avoids SharedPreferences stale-cache issues across :slot_01 .. :slot_12 processes.
 */
object MuseStore {
    const val MAX_SLOTS = 12
    private const val FILE_NAME = "muse_space_store.json"

    private fun storeFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun load(context: Context): MuseStoreData {
        val file = storeFile(context)
        if (!file.exists()) {
            val defaults = createDefaults()
            save(context, defaults)
            return defaults
        }
        return try {
            val raw = file.readText(Charsets.UTF_8)
            val root = JSONObject(raw)

            val accounts = mutableListOf<AccountSlot>()
            val accArr = root.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until accArr.length()) {
                val o = accArr.getJSONObject(i)
                accounts.add(
                    AccountSlot(
                        slot = o.optInt("slot", i + 1),
                        name = o.optString("name", "Muse %02d".format(i + 1)),
                        url = o.optString("url", "https://muse.ai"),
                        status = o.optString("status", AccountSlot.STATUS_READY),
                        note = o.optString("note", ""),
                        tag = o.optString("tag", "usa, video"),
                        timezone = o.optString("timezone", "America/New_York"),
                        colorHex = o.optString("colorHex", AccountSlot.PALETTE[i % AccountSlot.PALETTE.size]),
                        lastOpenedMs = o.optLong("lastOpenedMs", 0L)
                    )
                )
            }
            if (accounts.isEmpty()) {
                accounts.addAll(createDefaultAccounts())
            }

            val prompts = mutableListOf<QuickPrompt>()
            val prArr = root.optJSONArray("prompts") ?: JSONArray()
            for (i in 0 until prArr.length()) {
                val o = prArr.getJSONObject(i)
                prompts.add(
                    QuickPrompt(
                        id = o.optString("id", "qp-$i"),
                        title = o.optString("title", "Prompt"),
                        text = o.optString("text", "")
                    )
                )
            }
            if (prompts.isEmpty()) {
                prompts.addAll(createDefaultPrompts())
            }

            MuseStoreData(
                accounts = accounts.sortedBy { it.slot }.toMutableList(),
                prompts = prompts,
                lastIpSummary = root.optString("lastIpSummary", ""),
                lastIpCountry = root.optString("lastIpCountry", ""),
                lastIpCheckedMs = root.optLong("lastIpCheckedMs", 0L)
            )
        } catch (_: Exception) {
            val defaults = createDefaults()
            save(context, defaults)
            defaults
        }
    }

    @Synchronized
    fun save(context: Context, data: MuseStoreData) {
        val root = JSONObject().apply {
            val accArr = JSONArray()
            data.accounts.sortedBy { it.slot }.forEach { accArr.put(it.toJson()) }
            put("accounts", accArr)

            val prArr = JSONArray()
            data.prompts.forEach { prArr.put(it.toJson()) }
            put("prompts", prArr)

            put("lastIpSummary", data.lastIpSummary)
            put("lastIpCountry", data.lastIpCountry)
            put("lastIpCheckedMs", data.lastIpCheckedMs)
        }

        val target = storeFile(context)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(root.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun exportJson(context: Context): String {
        val file = storeFile(context)
        return if (file.exists()) file.readText(Charsets.UTF_8) else ""
    }

    fun importJson(context: Context, jsonText: String): Boolean {
        return try {
            val root = JSONObject(jsonText)
            if (!root.has("accounts")) return false
            val target = storeFile(context)
            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(2), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString(2), Charsets.UTF_8)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun createDefaults(): MuseStoreData = MuseStoreData(
        accounts = createDefaultAccounts(),
        prompts = createDefaultPrompts()
    )

    private fun createDefaultAccounts(): MutableList<AccountSlot> =
        (1..MAX_SLOTS).map { i ->
            AccountSlot(
                slot = i,
                name = "Muse %02d".format(i),
                url = "https://muse.ai",
                status = AccountSlot.STATUS_READY,
                note = "",
                tag = "usa, video",
                timezone = "America/New_York",
                colorHex = AccountSlot.PALETTE[(i - 1) % AccountSlot.PALETTE.size]
            )
        }.toMutableList()

    private fun createDefaultPrompts(): MutableList<QuickPrompt> = mutableListOf(
        QuickPrompt(
            id = "qp-cinematic",
            title = "Cinematic Video Prompt",
            text = "Create a 10-second cinematic 4K vertical video (9:16), natural lighting, smooth handheld camera movement, crisp audio, realistic motion: "
        ),
        QuickPrompt(
            id = "qp-product",
            title = "Product Showcase",
            text = "Generate a clean studio product video with slow rotating camera shot, dramatic softbox lighting, minimal dark background, smooth transitions: "
        ),
        QuickPrompt(
            id = "qp-continue",
            title = "Continue Task",
            text = "Continue from the previous scene keeping the exact same character, lighting, style, and camera mood."
        )
    )
}
