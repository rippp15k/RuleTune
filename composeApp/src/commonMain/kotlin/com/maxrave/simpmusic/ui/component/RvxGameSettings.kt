package com.maxrave.simpmusic.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.maxrave.domain.manager.DataStoreManager
import kotlinx.coroutines.flow.first

private const val KEY = "rvx_guitar"

/** Every chord that can be put on the buttons. */
internal val ALL_CHORDS: List<String> =
    listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B").let { roots -> roots + roots.map { it + "m" } }

private val FIRST_CHORDS = listOf("C", "D", "E", "F", "G", "A", "Am", "Bm", "Dm", "Em")

/** What the player chose for the guitar; kept between visits. */
internal object RvxGameSettings {
    var tone by mutableStateOf(0)
    var volume by mutableStateOf(0.8f)
    var vibrate by mutableStateOf(true)
    var chords by mutableStateOf(FIRST_CHORDS)

    suspend fun load(store: DataStoreManager) {
        val saved = store.getString(KEY).first()?.split(';') ?: return
        tone = saved.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 2) ?: tone
        volume = saved.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: volume
        vibrate = saved.getOrNull(2) != "0"
        saved.getOrNull(3)?.split(',')?.filter { it in ALL_CHORDS }?.takeIf { it.isNotEmpty() }?.let { chords = it }
    }

    suspend fun save(store: DataStoreManager) {
        store.putString(KEY, "$tone;$volume;${if (vibrate) 1 else 0};${chords.joinToString(",")}")
    }
}
