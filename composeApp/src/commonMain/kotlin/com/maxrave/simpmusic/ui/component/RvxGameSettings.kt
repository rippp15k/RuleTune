package com.maxrave.simpmusic.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.maxrave.domain.manager.DataStoreManager
import kotlinx.coroutines.flow.first

private const val KEY = "rvx_guitar"

/** How many guitars there are to choose from. */
internal const val KITS = 6

/** What the player chose for the guitar; kept between visits. */
internal object RvxGameSettings {
    var tone by mutableStateOf(0)
    var volume by mutableStateOf(1f)
    var vibrate by mutableStateOf(true)
    /** How loud the song plays under the guitar, against the player's own level. */
    var songVolume by mutableStateOf(0.2f)

    suspend fun load(store: DataStoreManager) {
        val saved = store.getString(KEY).first()?.split(';') ?: return
        tone = saved.getOrNull(0)?.toIntOrNull()?.coerceIn(0, KITS - 1) ?: tone
        volume = saved.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: volume
        vibrate = saved.getOrNull(2) != "0"
        songVolume = saved.getOrNull(5)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: songVolume
    }

    suspend fun save(store: DataStoreManager) {
        store.putString(KEY, "$tone;$volume;${if (vibrate) 1 else 0};1;;$songVolume")
    }
}
