package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.maxrave.domain.RvxChords
import com.maxrave.domain.data.entities.SongEntity
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.repository.SongRepository
import com.maxrave.simpmusic.expect.RvxGameWindow
import com.maxrave.simpmusic.expect.rvxGuitarVoice
import com.maxrave.simpmusic.ui.icon.ArrowForwardIos
import com.maxrave.simpmusic.ui.icon.Close
import com.maxrave.simpmusic.ui.icon.Pause
import com.maxrave.simpmusic.ui.icon.PlayArrow
import com.maxrave.simpmusic.ui.icon.SimpIcons
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/** The notes of each chord from the top string (low E) to the bottom one. */
private val VOICINGS =
    mapOf(
        "C" to intArrayOf(43, 48, 52, 55, 60, 64),
        "G" to intArrayOf(43, 47, 50, 55, 59, 67),
        "Am" to intArrayOf(40, 45, 52, 57, 60, 64),
        "F" to intArrayOf(41, 48, 53, 57, 60, 65),
        "D" to intArrayOf(45, 50, 57, 62, 66, 69),
        "Dm" to intArrayOf(45, 50, 57, 62, 65, 69),
        "Em" to intArrayOf(40, 47, 52, 55, 59, 64),
        "E" to intArrayOf(40, 47, 52, 56, 59, 64),
        "Bm" to intArrayOf(42, 47, 54, 59, 62, 66),
    )

private class Tune(
    val name: String,
    val chords: List<String>,
    /** Seconds between two notes. */
    val step: Float,
)

/** Practice progressions of our own; no song's melody is copied. */
private val TUNES =
    listOf(
        Tune("Santai", listOf("C", "G", "Am", "F"), 0.62f),
        Tune("Senja", listOf("D", "Bm", "G", "Em"), 0.52f),
        Tune("Ngebut", listOf("Em", "C", "G", "D"), 0.40f),
    )

/** Which string each note of a chord's eight is on: an ordinary picking pattern. */
private val PATTERN = intArrayOf(1, 3, 4, 5, 2, 4, 3, 5)

private const val TRAVEL = 2.4f
private const val WINDOW = 0.22f
private const val ROUNDS = 2
private const val COUNTDOWN = 3f

/** The six open strings, low E first. */
private val OPEN_STRINGS = intArrayOf(40, 45, 50, 55, 59, 64)

/** The note a string sounds in [chord]; a string the shape leaves out plays its nearest neighbour's. */
private fun midiOf(
    chord: String,
    string: Int,
): Int? {
    VOICINGS[chord]?.let { return it[string] }
    val frets = RvxChords.shape(chord) ?: return null
    val used = (0..5).filter { frets[it] >= 0 }.minByOrNull { abs(it - string) } ?: return null
    return OPEN_STRINGS[used] + frets[used]
}

/** One note for every beat of the song, on a string its chord really uses. */
private fun chartOf(sheet: List<RvxChords.Heard>): List<Note> {
    val notes = ArrayList<Note>()
    var last = ""
    var step = 0
    var before = -1f
    for (beat in sheet) {
        val at = beat.ms / 1000f
        if (beat.name.isEmpty() || at - before < 0.3f) continue
        val frets = RvxChords.shape(beat.name) ?: continue
        val used = (0..5).filter { frets[it] >= 0 }
        if (beat.name != last || beat.down) step = 0
        // The bass string first, then the upper ones in turn.
        val string = if (step == 0) used.first() else used.takeLast(3)[intArrayOf(0, 1, 2, 1)[(step - 1) % 4]]
        notes += Note(at, string, beat.name)
        last = beat.name
        before = at
        step++
    }
    return notes
}

/** What is being played along to; a practice tune has no [song]. */
private class Session(
    val title: String,
    val song: SongEntity?,
    val tune: Tune?,
)

private enum class Stage { TURN, PICK, LOADING, PLAY }

private class Note(
    val at: Float,
    val string: Int,
    val chord: String,
) {
    var hit = false
    var gone = false
}

private fun chart(tune: Tune): List<Note> =
    List(tune.chords.size * ROUNDS * PATTERN.size) { i ->
        val chord = tune.chords[(i / PATTERN.size) % tune.chords.size]
        // The first note of a chord is its bass string.
        val string = if (i % PATTERN.size == 0) (if (chord in setOf("D", "Dm")) 1 else 0) else PATTERN[i % PATTERN.size]
        Note(TRAVEL + i * tune.step, string, chord)
    }

/** Whether the game is open. Kept outside the screen so it survives Home being rebuilt. */
object RvxGame {
    var open by mutableStateOf(false)
}

/** The card on Home, under the streak, that opens the game. */
@Composable
fun RvxGameCard(onPlay: (String) -> Unit) {
    val indonesian = Locale.current.language.let { it == "id" || it == "in" }
    val handler = koinInject<MediaPlayerHandler>()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .rvxPress()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .clickable {
                    // The game makes its own sound, so the song stops first.
                    handler.player.pause()
                    RvxGame.open = true
                }.padding(18.dp),
    ) {
        Canvas(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF5A2E1A))) {
            drawCircle(Color(0xFF120905), size.width * 0.3f)
            drawCircle(Color(0xFFD9A441), size.width * 0.34f, style = Stroke(2.dp.toPx()))
            for (i in 0..5) {
                val y = size.height * (0.2f + i * 0.12f)
                drawLine(Color(0xFFE8D3A8), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                if (indonesian) "Main gitar" else "Play guitar",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (indonesian) "Pilih lagu, lalu petik mengikuti chord-nya" else "Pick a song and play its chords",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        Icon(
            SimpIcons.ArrowForwardIos,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
    if (RvxGame.open) RvxGameScreen(indonesian, onPlay) { RvxGame.open = false }
}

/**
 * The game is drawn lying on its side inside the upright screen: the phone is held with its top to the
 * right. Nothing asks the system to rotate, so a rotation lock does not matter and the picture never flips
 * back. Touches are turned along with the drawing.
 */
@Composable
private fun RvxGameScreen(
    indonesian: Boolean,
    onPlay: (String) -> Unit,
    onClose: () -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    var stage by remember { mutableStateOf(Stage.TURN) }
    var session by remember { mutableStateOf<Session?>(null) }
    var notes by remember { mutableStateOf(emptyList<Note>()) }

    fun leave() {
        if (session?.song != null) handler.player.pause()
        onClose()
    }

    // The back gesture goes one step back, and only leaves from the first screens.
    fun back() {
        if (stage == Stage.PLAY || stage == Stage.LOADING) {
            if (session?.song != null) handler.player.pause()
            stage = Stage.PICK
        } else {
            leave()
        }
    }

    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        RvxGameWindow { if (stage == Stage.TURN) stage = Stage.PICK }
        Box(Modifier.fillMaxSize().background(Color(0xFF08060A))) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { (fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.94f)) togetherWith fadeOut(tween(180)) },
                label = "game",
            ) { shown ->
                if (shown == Stage.TURN) {
                    TurnPhone(indonesian, onReady = { stage = Stage.PICK }, onCancel = ::leave)
                } else {
                    Sideways {
                        when (shown) {
                            Stage.PICK ->
                                SongPicker(indonesian, onClose = ::leave) { picked ->
                                    session = picked
                                    val tune = picked.tune
                                    if (tune != null) {
                                        notes = chart(tune)
                                        stage = Stage.PLAY
                                    } else {
                                        stage = Stage.LOADING
                                    }
                                }
                            Stage.LOADING ->
                                session?.song?.let { song ->
                                    Loading(indonesian, song, onPlay, onBack = ::back) {
                                        notes = it
                                        stage = Stage.PLAY
                                    }
                                }
                            else -> session?.let { Guitar(indonesian, it, notes, onClose = ::leave, onBack = ::back) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Sideways(content: @Composable () -> Unit) {
    Box(
        Modifier.layout { measurable, constraints ->
            val wide = constraints.maxHeight
            val tall = constraints.maxWidth
            val placeable = measurable.measure(Constraints.fixed(wide, tall))
            layout(tall, wide) {
                placeable.placeWithLayer((tall - wide) / 2, (wide - tall) / 2) { rotationZ = -90f }
            }
        },
    ) {
        content()
    }
}

/** Asks for the phone to be turned: a little phone that keeps rolling over to the right. */
@Composable
private fun TurnPhone(
    indonesian: Boolean,
    onReady: () -> Unit,
    onCancel: () -> Unit,
) {
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "turn",
    )
    // Rests upright, rolls over, rests lying down.
    val rolled = FastOutSlowInEasing.transform(((turn - 0.2f) / 0.45f).coerceIn(0f, 1f))
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) {
        val accent = MaterialTheme.colorScheme.primary
        Canvas(Modifier.size(220.dp)) {
            val wide = size.width * 0.34f
            val tall = size.width * 0.66f
            drawArc(
                accent,
                startAngle = -80f,
                sweepAngle = 70f,
                useCenter = false,
                style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
            )
            val tip = Offset(center.x + cos(-10f * PI.toFloat() / 180f) * size.width / 2, center.y + sin(-10f * PI.toFloat() / 180f) * size.width / 2)
            drawLine(accent, tip, tip + Offset(-14.dp.toPx(), -10.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            drawLine(accent, tip, tip + Offset(8.dp.toPx(), -15.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            rotate(90f * rolled) {
                val corner = Offset(center.x - wide / 2, center.y - tall / 2)
                drawRoundRect(Color.White, corner, Size(wide, tall), CornerRadius(18.dp.toPx()), style = Stroke(4.dp.toPx()))
                drawLine(Color.White, Offset(center.x - wide * 0.16f, corner.y + 12.dp.toPx()), Offset(center.x + wide * 0.16f, corner.y + 12.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
                for (i in 0..5) {
                    val x = center.x + (i - 2.5f) * wide * 0.11f
                    drawLine(Color(0xFFD8A866), Offset(x, center.y - tall * 0.28f), Offset(x, center.y + tall * 0.3f), 1.5.dp.toPx())
                }
            }
        }
        Text(if (indonesian) "Miringkan HP ke kanan" else "Turn your phone to the right", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            if (indonesian) "Bagian atas HP menghadap ke kanan. Kunci orientasi boleh tetap menyala." else "Point the top of the phone to the right. Rotation lock can stay on.",
            color = Color(0xFF9E9EA6),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
        )
        Pill(if (indonesian) "Sudah miring" else "I have turned it", MaterialTheme.colorScheme.primary, onReady)
        Text(
            if (indonesian) "Batal" else "Cancel",
            color = Color(0xFF9E9EA6),
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 12.dp).clip(CircleShape).clickable(onClick = onCancel).padding(horizontal = 24.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun Pill(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Text(
        text,
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.rvxPress().clip(CircleShape).background(color).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 11.dp),
    )
}

@Composable
private fun RoundButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(38.dp).rvxPress().clip(CircleShape).background(Color(0xCC1C1C1E)).clickable(onClick = onClick),
    ) {
        content()
    }
}

@Composable
private fun SongPicker(
    indonesian: Boolean,
    onClose: () -> Unit,
    onPick: (Session) -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    val repository = koinInject<SongRepository>()
    val playing by handler.nowPlayingState.collectAsStateWithLifecycle()
    val downloaded by remember { repository.getDownloadedSongs() }.collectAsStateWithLifecycle(null)
    val liked by remember { repository.getLikedSongs() }.collectAsStateWithLifecycle(emptyList())
    val most by remember { repository.getMostPlayedSongs() }.collectAsStateWithLifecycle(emptyList())
    val songs =
        remember(playing, downloaded, liked, most) {
            (listOfNotNull(playing.songEntity) + most + liked + downloaded.orEmpty()).distinctBy { it.videoId }
        }

    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundButton(onClose) { Icon(SimpIcons.Close, contentDescription = if (indonesian) "Tutup" else "Close", tint = Color.White) }
            Text(if (indonesian) "Pilih lagu" else "Pick a song", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
            Text(if (indonesian) "Latihan:" else "Practice:", color = Color(0xFF9E9EA6), fontSize = 13.sp)
            TUNES.forEach { tune -> Pill(tune.name, Color(0xFF2C2C2E)) { onPick(Session(tune.name, null, tune)) } }
        }
        if (songs.isEmpty()) {
            Text(
                if (indonesian) "Belum ada lagu di sini. Putar satu lagu dulu, lalu buka lagi." else "No songs yet. Play one first, then come back.",
                color = Color(0xFF9E9EA6),
                fontSize = 14.sp,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .rvxAppear(index.coerceAtMost(8))
                            .rvxPress()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1C1C1E))
                            .clickable { onPick(Session(song.title, song, null)) }
                            .padding(8.dp),
                ) {
                    AsyncImage(
                        model = song.thumbnails,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artistName?.joinToString().orEmpty(), color = Color(0xFF9E9EA6), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Plays the song, holds it at the start and waits for its chords. */
@Composable
private fun Loading(
    indonesian: Boolean,
    song: SongEntity,
    onPlay: (String) -> Unit,
    onBack: () -> Unit,
    onReady: (List<Note>) -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    val sheets by RvxChords.sheets.collectAsStateWithLifecycle()
    val failures by RvxChords.failed.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var empty by remember { mutableStateOf(false) }

    LaunchedEffect(song.videoId, attempt) {
        if (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true) onPlay(song.videoId)
        // The song has to be the current one before it can be held.
        var waited = 0
        while (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true && waited < 150) {
            delay(100)
            waited++
        }
        delay(400)
        handler.player.pause()
        started = false
        RvxChords.failed.value -= song.videoId
        RvxChords.wanted.value = null
        delay(100)
        RvxChords.wanted.value = song.videoId
        started = true
    }

    val sheet = sheets[song.videoId]
    val failed = started && sheet == null && song.videoId in failures
    LaunchedEffect(started, sheet) {
        if (!started || sheet == null) return@LaunchedEffect
        // In the recording's own key, so the guitar matches what is heard; hand corrections win.
        val shown =
            RvxChords.view(
                sheet,
                0,
                RvxChords.delays.value[song.videoId] ?: 0,
                false,
                RvxChords.fixes.value[song.videoId].orEmpty(),
            )
        val chart = chartOf(shown)
        if (chart.isEmpty()) {
            empty = true
        } else {
            handler.player.pause()
            onReady(chart)
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(36.dp),
    ) {
        if (!failed && !empty) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Text(song.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                failed -> if (indonesian) "Lagu ini belum bisa dibaca. Periksa internet, lalu coba lagi." else "This song could not be read. Check your connection and try again."
                empty -> if (indonesian) "Tidak ada chord yang terdengar di lagu ini." else "No chords were heard in this song."
                else -> if (indonesian) "Membaca chord..." else "Reading the chords..."
            },
            color = Color(0xFF9E9EA6),
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (indonesian) "Kembali" else "Back", Color(0xFF2C2C2E), onBack)
            if (failed) Pill(if (indonesian) "Coba lagi" else "Try again", MaterialTheme.colorScheme.primary) { attempt++ }
        }
    }
}

@Composable
private fun Guitar(
    indonesian: Boolean,
    session: Session,
    chartNotes: List<Note>,
    onClose: () -> Unit,
    onBack: () -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    val voice = remember { rvxGuitarVoice() }
    DisposableEffect(voice) { onDispose { voice.release() } }
    val haptic = LocalHapticFeedback.current

    // Raised to play the same chart again.
    var round by remember { mutableIntStateOf(0) }
    val notes = remember(chartNotes, round) { chartNotes.map { Note(it.at, it.string, it.chord) } }
    val chords = remember(chartNotes) { chartNotes.map { it.chord }.distinct() }
    val shown = remember(round) { mutableStateListOf<String>().apply { addAll(chords.take(5)) } }
    var chord by remember(round) { mutableStateOf(chords.first()) }
    var score by remember(round) { mutableIntStateOf(0) }
    var combo by remember(round) { mutableIntStateOf(0) }
    var hits by remember(round) { mutableIntStateOf(0) }
    var finished by remember(round) { mutableStateOf(false) }
    var paused by remember(round) { mutableStateOf(false) }
    val clock = remember(round) { mutableFloatStateOf(-COUNTDOWN) }
    val plucked = remember(round) { FloatArray(6) { -100f } }
    var struckAt by remember(round) { mutableFloatStateOf(-100f) }

    LaunchedEffect(round) {
        val song = session.song
        if (song != null) {
            handler.player.pause()
            handler.player.seekTo(0L)
        }
        var last = -1L
        var running = false
        var elapsed = -COUNTDOWN
        while (true) {
            val frame = withFrameNanos { it }
            val step = if (last < 0L) 0f else (frame - last) / 1_000_000_000f
            last = frame
            if (paused) {
                // The strings keep settling while the song stands still.
                if (running && song != null) handler.player.pause()
                running = false
                continue
            }
            if (elapsed < 0f) {
                elapsed += step
            } else if (song != null) {
                if (!running) {
                    handler.player.play()
                    running = true
                }
                if (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true) {
                    // The player went on to another song.
                    handler.player.pause()
                    finished = true
                    break
                }
                elapsed = handler.player.currentPosition / 1000f
            } else {
                elapsed += step
            }
            clock.floatValue = elapsed
            for (note in notes) {
                if (!note.hit && !note.gone && elapsed - note.at > WINDOW) {
                    note.gone = true
                    combo = 0
                }
            }
            notes.firstOrNull { !it.hit && !it.gone }?.let { next ->
                if (next.chord != chord && next.at - elapsed < 0.6f) {
                    chord = next.chord
                    if (chord !in shown) {
                        // Makes room by dropping the chord that is needed furthest from now.
                        val later = notes.filter { it.at > elapsed }.map { it.chord }
                        val drop = shown.indices.maxByOrNull { i -> later.indexOf(shown[i]).let { if (it < 0) Int.MAX_VALUE else it } } ?: 0
                        shown[drop] = chord
                    }
                }
            }
            if (elapsed > notes.last().at + 1.5f) {
                finished = true
                if (song != null) handler.player.pause()
                break
            }
        }
    }

    // Strings are timed on their own clock, so they still shake during the count and when paused.
    var beat by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) beat = withFrameNanos { (it - start) / 1_000_000_000f }
    }

    fun pluck(string: Int) {
        plucked[string] = beat
        val now = clock.floatValue
        val due =
            if (finished || paused) null else notes.firstOrNull { !it.hit && !it.gone && it.string == string && abs(it.at - now) <= WINDOW }
        if (due != null) {
            due.hit = true
            hits++
            combo++
            score += 100 * multiplier(combo)
            struckAt = beat
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        midiOf(due?.chord ?: chord, string)?.let { voice.pluck(string, it) }
    }

    Box(Modifier.fillMaxSize()) {
        // The guitar itself does not move, so it is not drawn again each frame.
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) { guitarBody() }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(round) {
                    awaitEachGesture {
                        val height = size.height.toFloat()
                        val half = height * 0.0675f
                        val last = HashMap<PointerId, Float>()

                        fun stringAt(y: Float) = (0..5).firstOrNull { abs(stringY(height, it) - y) <= half }

                        val first = awaitFirstDown()
                        last[first.id] = first.position.y
                        stringAt(first.position.y)?.let(::pluck)
                        do {
                            val event = awaitPointerEvent()
                            for (change in event.changes) {
                                if (!change.pressed) {
                                    last.remove(change.id)
                                    continue
                                }
                                val y = change.position.y
                                val before = last.put(change.id, y)
                                if (before == null) {
                                    stringAt(y)?.let(::pluck)
                                } else {
                                    // A swipe sounds every string it passes over, in that order.
                                    val crossed = (0..5).filter { (stringY(height, it) - before) * (stringY(height, it) - y) < 0f }
                                    (if (y >= before) crossed else crossed.reversed()).forEach(::pluck)
                                }
                                change.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            val now = clock.floatValue
            val w = size.width
            val line = w * STRIKE
            val flash = (1f - (beat - struckAt) * 4f).coerceIn(0f, 1f)
            // A thin light that crosses the fretboard with every note.
            notes.firstOrNull { it.at - now > 0f }?.let { next ->
                val x = line + (w - line) * ((next.at - now) / TRAVEL).coerceAtMost(1f)
                drawLine(Color(0x88E9D8FF), Offset(x + 6.dp.toPx(), stringY(size.height, 0)), Offset(x - 6.dp.toPx(), stringY(size.height, 5)), 4.dp.toPx(), StrokeCap.Round)
            }
            strikeBar(flash)
            strings(beat, plucked)
            for (note in notes) {
                val ahead = note.at - now
                if (note.hit || ahead > TRAVEL || ahead < -WINDOW * 2) continue
                val at = Offset(line + (w - line) * ahead / TRAVEL, stringY(size.height, note.string))
                val near = abs(ahead) <= WINDOW
                noteDot(at, if (note.gone) Color(0xFF77737A) else if (near) Color(0xFFFFC93C) else Color(0xFFC9D2FF), near)
            }
            // A ring that bursts from the bar on a hit.
            val since = beat - struckAt
            if (since < 0.35f) {
                for (s in 0..5) {
                    if (beat - plucked[s] > 0.35f) continue
                    drawCircle(Color(0xFFFFC93C).copy(alpha = 1f - since / 0.35f), 12.dp.toPx() + since * 110.dp.toPx(), Offset(line, stringY(size.height, s)), style = Stroke(3.dp.toPx()))
                }
            }
        }

        // Score, and the controls down the left side.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(start = 30.dp, top = 6.dp),
        ) {
            RoundButton(onClose) { Icon(SimpIcons.Close, contentDescription = if (indonesian) "Keluar" else "Exit", tint = Color.White) }
            Text(
                (if (indonesian) "Skor: " else "Score: ") + score,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(Color(0xCC1C1C1E)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Text(session.title, color = Color(0xFF9E9EA6), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(180.dp))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 30.dp, bottom = 10.dp),
        ) {
            RoundButton({ paused = !paused }) {
                Icon(
                    if (paused) SimpIcons.PlayArrow else SimpIcons.Pause,
                    contentDescription = if (indonesian) "Jeda" else "Pause",
                    tint = Color.White,
                )
            }
            // Stop: back to the list of songs.
            RoundButton(onBack) { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(Color.White)) }
        }

        // The chord buttons of this song, the one to hold lit up.
        Column(
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 30.dp),
        ) {
            shown.forEach { name ->
                val on = name == chord
                val scale by animateFloatAsState(if (on) 1.15f else 1f, spring(dampingRatio = 0.45f), label = "chord")
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }.size(48.dp)
                            .clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.primary else Color(0xFFF2EFF4))
                            .border(3.dp, Color(0x55000000), CircleShape)
                            .clickable { chord = name },
                ) {
                    Text(name, color = if (on) Color.White else Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        AnimatedVisibility(
            visible = multiplier(combo) > 1 && !finished,
            enter = scaleIn(spring(dampingRatio = 0.4f)) + fadeIn(),
            exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Text("x${multiplier(combo)}", color = Color(0xFFFFB020), fontSize = 44.sp, fontWeight = FontWeight.ExtraBold)
        }

        val count by remember(round) { derivedStateOf { ceil(-clock.floatValue).toInt() } }
        if (count > 0 && !paused) {
            Text("$count", color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.Center))
        }

        if (finished || paused) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xF21C1C1E))
                        .padding(22.dp),
            ) {
                Text(
                    if (finished) {
                        (if (indonesian) "Selesai! Kena " else "Done! Hit ") + "$hits/${notes.size}, " +
                            (if (indonesian) "skor " else "score ") + score
                    } else {
                        if (indonesian) "Dijeda" else "Paused"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill(if (indonesian) "Lagu lain" else "Other song", Color(0xFF2C2C2E), onBack)
                    Pill(if (indonesian) "Ulangi" else "Restart", Color(0xFF2C2C2E)) { round++ }
                    if (!finished) Pill(if (indonesian) "Lanjut" else "Resume", MaterialTheme.colorScheme.primary) { paused = false }
                }
            }
        }
    }
}

private fun multiplier(combo: Int) = if (combo >= 20) 3 else if (combo >= 8) 2 else 1
