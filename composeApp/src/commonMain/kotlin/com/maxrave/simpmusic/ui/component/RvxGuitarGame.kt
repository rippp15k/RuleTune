package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.maxrave.domain.RvxChords
import com.maxrave.domain.data.entities.SongEntity
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.repository.SongRepository
import com.maxrave.simpmusic.expect.RvxGameWindow
import com.maxrave.simpmusic.expect.ui.PlatformBackHandler
import com.maxrave.simpmusic.ui.icon.ArrowBackIosNew
import com.maxrave.simpmusic.ui.icon.ArrowForwardIos
import com.maxrave.simpmusic.ui.icon.SimpIcons
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.rvx_game_bg
import simpmusic.composeapp.generated.resources.rvx_mode_free
import simpmusic.composeapp.generated.resources.rvx_mode_practice
import simpmusic.composeapp.generated.resources.rvx_mode_song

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

internal class Tune(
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

/** The six open strings, low E first. */
private val OPEN_STRINGS = intArrayOf(40, 45, 50, 55, 59, 64)

/** The note a string sounds in [chord]; a string the shape leaves out plays its nearest neighbour's. */
internal fun midiOf(
    chord: String,
    string: Int,
): Int? {
    VOICINGS[chord]?.let { return it[string] }
    val frets = RvxChords.shape(chord) ?: return null
    val used = (0..5).filter { frets[it] >= 0 }.minByOrNull { abs(it - string) } ?: return null
    return OPEN_STRINGS[used] + frets[used]
}

/** What is being played along to; a practice tune has no [song]. */
internal class Session(
    val title: String,
    val song: SongEntity?,
    val tune: Tune?,
)

private enum class Stage { TURN, MODE, PICK, PRACTICE, LOADING, PLAY }

/** A practice tune written out as beats, four to a chord, twice through. */
private fun beatsOf(tune: Tune): List<RvxChords.Heard> =
    List(tune.chords.size * ROUNDS * 4) { i ->
        RvxChords.Heard((i * tune.step * 1_000).toLong() + 2_500L, tune.chords[(i / 4) % tune.chords.size], down = i % 4 == 0)
    }

private const val ROUNDS = 2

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
                if (indonesian) "Main bareng lagu, latihan, atau genjreng bebas" else "Play along, practise or strum freely",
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
}

/** Draws the game over the whole app. It sits at the root, so nothing shows around it. */
@Composable
fun RvxGameHost(onPlay: (String) -> Unit) {
    val indonesian = Locale.current.language.let { it == "id" || it == "in" }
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
    var sheet by remember { mutableStateOf(emptyList<RvxChords.Heard>()) }
    val store = koinInject<DataStoreManager>()
    LaunchedEffect(Unit) { RvxGameSettings.load(store) }

    fun leave() {
        if (session?.song != null) handler.player.pause()
        onClose()
    }

    // Back goes one step, to the screen this one was opened from.
    fun back() {
        val current = session
        stage =
            when (stage) {
                Stage.TURN, Stage.MODE -> return leave()
                Stage.PICK, Stage.PRACTICE -> Stage.MODE
                Stage.LOADING -> Stage.PICK
                Stage.PLAY ->
                    when {
                        current?.song != null -> Stage.PICK
                        current?.tune != null -> Stage.PRACTICE
                        else -> Stage.MODE
                    }
            }
        if (current?.song != null) handler.player.pause()
    }

    PlatformBackHandler(enabled = true, onBack = ::back)
    // Touches stop here; the app underneath must not feel them.
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        RvxGameWindow { if (stage == Stage.TURN) stage = Stage.MODE }
        Box(Modifier.fillMaxSize().background(Color(0xFF08060A))) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { (fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.94f)) togetherWith fadeOut(tween(180)) },
                label = "game",
            ) { shown ->
                if (shown == Stage.TURN) {
                    TurnPhone(indonesian, onReady = { stage = Stage.MODE }, onCancel = ::leave)
                } else {
                    Sideways {
                        when (shown) {
                            Stage.MODE ->
                                ModePicker(indonesian, onBack = ::back) { mode ->
                                    if (mode == Stage.PLAY) {
                                        session = Session(if (indonesian) "Main bebas" else "Free play", null, null)
                                    }
                                    stage = mode
                                }
                            Stage.PICK ->
                                SongPicker(indonesian, onBack = ::back) { picked ->
                                    session = picked
                                    stage = Stage.LOADING
                                }
                            Stage.PRACTICE ->
                                PracticePicker(indonesian, onBack = ::back) { tune ->
                                    session = Session(tune.name, null, tune)
                                    sheet = beatsOf(tune)
                                    stage = Stage.PLAY
                                }
                            Stage.LOADING ->
                                session?.song?.let { song ->
                                    Loading(indonesian, song, onPlay, onBack = ::back) {
                                        sheet = it
                                        stage = Stage.PLAY
                                    }
                                }
                            else ->
                                session?.let {
                                    if (it.song == null && it.tune == null) {
                                        RvxFreeGuitar(indonesian, onBack = ::back)
                                    } else {
                                        RvxHighway(indonesian, it, sheet, onClose = ::leave, onBack = ::back)
                                    }
                                }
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
    Box(Modifier.padding(20.dp)) { BackButton(indonesian, onCancel) }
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
internal fun Pill(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Text(
        text,
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.rvxPress().clip(CircleShape).background(color).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 14.dp),
    )
}

@Composable
internal fun RoundButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).rvxPress().clip(CircleShape).background(Color(0xCC1C1C1E)).clickable(onClick = onClick),
    ) {
        content()
    }
}

@Composable
internal fun BackButton(
    indonesian: Boolean,
    onClick: () -> Unit,
) {
    RoundButton(onClick) {
        Icon(
            SimpIcons.ArrowBackIosNew,
            contentDescription = if (indonesian) "Kembali" else "Back",
            tint = Color.White,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A screen of the game outside the guitar itself: the stage picture, a back button and a title. */
@Composable
private fun GameScreen(
    indonesian: Boolean,
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Image(
            painterResource(Res.drawable.rvx_game_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BackButton(indonesian, onBack)
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

/** The three ways to play, each on a card with its own picture. [Stage.PLAY] stands for free play. */
@Composable
private fun ModePicker(
    indonesian: Boolean,
    onBack: () -> Unit,
    onPick: (Stage) -> Unit,
) {
    GameScreen(indonesian, if (indonesian) "Main gitar" else "Play guitar", onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
            ModeCard(
                0,
                Res.drawable.rvx_mode_song,
                if (indonesian) "Lagu" else "Song",
                if (indonesian) "Main bareng lagu pilihanmu" else "Play along with your music",
                Modifier.weight(1f),
            ) { onPick(Stage.PICK) }
            ModeCard(
                1,
                Res.drawable.rvx_mode_practice,
                if (indonesian) "Latihan" else "Practice",
                if (indonesian) "Irama pendek buat pemanasan" else "Short tunes to warm up",
                Modifier.weight(1f),
            ) { onPick(Stage.PRACTICE) }
            ModeCard(
                2,
                Res.drawable.rvx_mode_free,
                if (indonesian) "Bebas" else "Free",
                if (indonesian) "Genjreng sesukamu" else "Strum as you like",
                Modifier.weight(1f),
            ) { onPick(Stage.PLAY) }
        }
    }
}

@Composable
private fun ModeCard(
    index: Int,
    picture: DrawableResource,
    title: String,
    subtitle: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxHeight()
            .rvxAppear(index * 2)
            .rvxPress(0.95f)
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
    ) {
        Image(painterResource(picture), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xE0000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color(0xFFD0D0D6), fontSize = 12.sp)
        }
    }
}

@Composable
private fun PracticePicker(
    indonesian: Boolean,
    onBack: () -> Unit,
    onPick: (Tune) -> Unit,
) {
    GameScreen(indonesian, if (indonesian) "Latihan" else "Practice", onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
            TUNES.forEachIndexed { index, tune ->
                ModeCard(
                    index,
                    Res.drawable.rvx_mode_practice,
                    tune.name,
                    tune.chords.joinToString("  "),
                    Modifier.weight(1f),
                ) { onPick(tune) }
            }
        }
    }
}

@Composable
private fun SongPicker(
    indonesian: Boolean,
    onBack: () -> Unit,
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

    GameScreen(indonesian, if (indonesian) "Pilih lagu" else "Pick a song", onBack) {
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
                            .background(Color(0xD91C1C1E))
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
    onReady: (List<RvxChords.Heard>) -> Unit,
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

    var seconds by remember(attempt) { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        while (true) {
            delay(1_000)
            seconds++
        }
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
        if (shown.none { it.name.isNotEmpty() }) {
            empty = true
        } else {
            handler.player.pause()
            onReady(shown)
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
                else ->
                    if (indonesian) "Membaca chord... ${seconds} detik. Cukup sekali per lagu." else "Reading the chords... ${seconds}s. Only once per song."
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
