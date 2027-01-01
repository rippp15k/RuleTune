package com.maxrave.simpmusic.ui.component

import com.maxrave.simpmusic.ui.screen.library.LibraryDynamicPlaylistType
import com.maxrave.simpmusic.ui.navigation.destination.library.LibraryDynamicPlaylistDestination
import com.maxrave.simpmusic.ui.icon.MoreVert
import com.maxrave.domain.data.entities.SongEntity
import androidx.navigation.NavController
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.maxrave.domain.repository.SongRepository
import com.maxrave.simpmusic.RvxStreak
import com.maxrave.simpmusic.ui.icon.Check
import com.maxrave.simpmusic.ui.icon.SimpIcons
import org.koin.compose.koinInject

/** Below the shortcuts on Home: the listening streak and the songs played most. */
@Composable
fun RvxHomeExtras(
    navController: NavController,
    onPlay: (String) -> Unit,
) {
    val indonesian = Locale.current.language.let { it == "id" || it == "in" }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 20.dp)) {
        RvxStreakCard(indonesian)
        RvxGameCard(onPlay)
        RvxMostPlayed(indonesian, navController, onPlay)
    }
}

@Composable
private fun RvxStreakCard(indonesian: Boolean) {
    val days by RvxStreak.days.collectAsStateWithLifecycle()
    val (today, hour) = RvxStreak.now()
    val streak = RvxStreak.streak(days, today)
    val litToday = RvxStreak.listened(days, today)
    val shownStreak by animateIntAsState(streak, tween(700), label = "streak")
    val minutes = (days[today] ?: 0) / 60
    val greeting =
        when (hour) {
            in 4..10 -> if (indonesian) "Selamat pagi" else "Good morning"
            in 11..14 -> if (indonesian) "Selamat siang" else "Good afternoon"
            in 15..17 -> if (indonesian) "Selamat sore" else "Good afternoon"
            else -> if (indonesian) "Selamat malam" else "Good evening"
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier
                .rvxAppear(1)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .padding(18.dp),
    ) {
        // The greeting and Share have a row of their own, so the count never has to squeeze.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(greeting, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (streak > 0) {
                Text(
                    if (indonesian) "Bagikan" else "Share",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier
                            .rvxPress(0.92f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                            .clickable { com.maxrave.simpmusic.RvxAccount.shareStreak(streak) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RvxFlame(litToday, Modifier.size(88.dp), streak)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "$shownStreak",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        if (indonesian) "hari beruntun" else "day streak",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                Text(
                    when {
                        !litToday && indonesian -> "Putar satu lagu buat jaga apinya"
                        !litToday -> "Play a song to keep it going"
                        indonesian -> "$minutes menit hari ini"
                        else -> "$minutes minutes today"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            val names = if (indonesian) listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min") else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            // Day 0 (1 January 1970) was a Thursday.
            ((today - 6)..today).forEach { day ->
                val lit = RvxStreak.listened(days, day)
                val fill by animateColorAsState(
                    if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                    tween(500),
                    label = "dayFill",
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(30.dp).clip(CircleShape).background(fill)) {
                        if (lit) Icon(SimpIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        names[((day + 3).mod(7L)).toInt()],
                        color = if (day == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RvxMostPlayed(
    indonesian: Boolean,
    navController: NavController,
    onPlay: (String) -> Unit,
) {
    val repository = koinInject<SongRepository>()
    val songs by remember { repository.getMostPlayedSongs() }.collectAsStateWithLifecycle(emptyList())
    if (songs.isEmpty()) return
    var menuSong by remember { mutableStateOf<SongEntity?>(null) }
    menuSong?.let { song ->
        NowPlayingBottomSheet(onDismiss = { menuSong = null }, song = song, navController = navController)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (indonesian) "Sering kamu putar" else "On repeat",
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            SectionHeaderButton(if (indonesian) "Lihat semua" else "See all") {
                navController.navigate(LibraryDynamicPlaylistDestination(type = LibraryDynamicPlaylistType.MostPlayed.toStringParams()))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(songs.take(10), key = { _, song -> song.videoId }) { index, song ->
                Column(
                    Modifier
                        .rvxAppear(index)
                        .width(132.dp)
                        .rvxPress()
                        .clickable { onPlay(song.videoId) },
                ) {
                    AsyncImage(
                        model = song.thumbnails,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier
                                .size(132.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.title,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                song.artistName?.joinToString(", ").orEmpty(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            SimpIcons.MoreVert,
                            contentDescription = if (indonesian) "Menu lagu" else "Song menu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier =
                                Modifier
                                    .clip(CircleShape)
                                    .clickable { menuSong = song }
                                    .padding(4.dp)
                                    .size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
