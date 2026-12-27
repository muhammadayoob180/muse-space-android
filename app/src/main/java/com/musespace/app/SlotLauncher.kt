package com.musespace.app

import android.content.Context
import android.content.Intent

object SlotLauncher {
    private val slotActivities = mapOf(
        1 to Slot01Activity::class.java,
        2 to Slot02Activity::class.java,
        3 to Slot03Activity::class.java,
        4 to Slot04Activity::class.java,
        5 to Slot05Activity::class.java,
        6 to Slot06Activity::class.java,
        7 to Slot07Activity::class.java,
        8 to Slot08Activity::class.java,
        9 to Slot09Activity::class.java,
        10 to Slot10Activity::class.java,
        11 to Slot11Activity::class.java,
        12 to Slot12Activity::class.java
    )

    fun openSlot(context: Context, slotNumber: Int) {
        val safeSlot = slotNumber.coerceIn(1, MuseStore.MAX_SLOTS)
        val cls = slotActivities[safeSlot] ?: Slot01Activity::class.java
        val intent = Intent(context, cls).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        context.startActivity(intent)
    }
}
