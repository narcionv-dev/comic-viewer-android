package com.kkabi.comicviewer.ui.home

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.EmptyState
import com.kkabi.comicviewer.ui.components.InfoPill
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.components.QuickChip
import com.kkabi.comicviewer.ui.components.rememberPressScale
import com.kkabi.comicviewer.ui.displayText
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.formatBytes
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.i18n.relativeTime
import com.kkabi.comicviewer.ui.theme.Amber300
import com.kkabi.comicviewer.ui.theme.Coral300
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.Coral500
import com.kkabi.comicviewer.ui.theme.Teal300
import kotlin.math.roundToInt

/**
 * 보관함(홈). 위에서 만화 주소를 붙여넣어 열고, 아래 알약 탭으로 최근 기록·즐겨찾기·보관함·저장된 화를 오간다.
 *
 * 코어의 [ReaderPositionStore.recent]와 [FavoritesStore.favoritesFlow]·[FavoritesStore.libraryFlow]를
 * 뷰모델이 구독해 둔 값을 그대로 그리기만 하고, "저장됨" 탭은 오프라인 저장소([com.kkabi.comicviewer.core.ChapterDownloadStore])의
 * 목록을 그대로 그린다.
 */
@Composable
fun HomeScreen(
    vm: ReaderViewModel,
    onOpenReader: () -> Unit,
    notify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val state = vm.state
    val clipboard = LocalClipboardManager.current

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var pendingOpen by remember { mutableStateOf(false) }

    // 오프라인으로 저장한 화 목록(코어 저장소의 StateFlow).
    val downloads by vm.downloadedChapters.collectAsState()

    // 주소를 열어 화가 도착하면 그때 뷰어로 넘어간다(로딩·오류는 홈에서 보여 준다).
    LaunchedEffect(pendingOpen, state.loading, state.chapter?.url) {
        if (pendingOpen && !state.loading && state.chapter != null) {
            pendingOpen = false
            onOpenReader()
        }
    }

    val open: (String) -> Unit = { url ->
        if (url.isBlank()) {
            notify(strings.openEmpty)
        } else {
            pendingOpen = true
            vm.load(url)
        }
    }

    val paste: () -> Unit = {
        val text = clipboard.getText()?.text?.trim().orEmpty()
        if (text.isBlank()) {
            notify(strings.pasteEmpty)
        } else {
            vm.onUrlChange(text)
            notify(strings.pasteDone)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.background,
                        colors.surfaceContainer.copy(alpha = 0.55f)
                    )
                )
            )
    ) {
        HomeGlow()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            HomeHeader(strings = strings, onOpenSettings = { settingsOpen = true })

            Spacer(Modifier.height(16.dp))
            OpenCard(
                url = state.urlInput,
                loading = state.loading,
                recent = vm.recent,
                onUrlChange = vm::onUrlChange,
                onOpen = { open(state.urlInput) },
                onPaste = paste,
                onClear = {
                    vm.onUrlChange("")
                    notify(strings.clearInput)
                },
                onPickRecent = { url ->
                    vm.onUrlChange(url)
                    notify(strings.fillInput)
                },
                strings = strings
            )

            state.error?.let { error ->
                Spacer(Modifier.height(10.dp))
                ErrorLine(message = error.displayText(strings), onRetry = { vm.load() }, retryLabel = strings.retry)
            }

            Spacer(Modifier.height(16.dp))
            PillTabRow(
                labels = listOf(strings.tabRecent, strings.tabFavorites, strings.tabLibrary, strings.tabOffline),
                selectedIndex = tab,
                onSelect = { tab = it },
                counts = listOf(vm.recent.size, vm.favorites.size, vm.library.size, downloads.size),
                compact = true
            )
            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Crossfade(
                    targetState = tab,
                    animationSpec = tween(200),
                    label = "homeTab"
                ) { current ->
                    when (current) {
                        0 -> RecentList(
                            items = vm.recent,
                            onOpen = open,
                            onRemove = { url ->
                                vm.forget(url)
                                notify(strings.removed)
                            }
                        )

                        1 -> FavoriteList(
                            items = vm.favorites,
                            onOpen = open,
                            onRemove = { url ->
                                vm.removeFavorite(url)
                                notify(strings.removed)
                            }
                        )

                        2 -> LibraryList(
                            items = vm.library,
                            onOpen = open,
                            onRemove = { url ->
                                vm.removeFromLibrary(url)
                                notify(strings.removed)
                            }
                        )

                        else -> OfflineList(
                            items = downloads,
                            onOpen = open,
                            onDelete = { summary ->
                                vm.deleteDownload(summary.url)
                                notify(strings.downloadRemoved)
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.55f))
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = strings.libraryHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (settingsOpen) {
        HomeSettingsSheet(vm = vm, onDismiss = { settingsOpen = false })
    }
}

/** 홈 뒤쪽의 은은한 빛무리. 화면 위쪽에만 색을 얹어 카드가 떠 보이게 한다. */
@Composable
private fun HomeGlow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Coral400.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.18f, size.height * 0.05f),
                        radius = size.width * 0.95f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Teal300.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.30f),
                        radius = size.width * 0.75f
                    )
                )
            }
    )
}

@Composable
private fun HomeHeader(strings: UiStrings, onOpenSettings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 4.dp, height = 18.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Coral400, Amber300)))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onBackground,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = strings.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainer.copy(alpha = 0.85f))
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = strings.settings,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * 주소를 넣는 히어로 카드.
 *
 * 붙여넣기·지우기 칩과 최근에 연 주소 칩을 함께 두어, 손가락 두 번이면 다시 읽던 작품으로 돌아간다.
 */
@Composable
private fun OpenCard(
    url: String,
    loading: Boolean,
    recent: List<ReaderPositionStore.RecentChapter>,
    onUrlChange: (String) -> Unit,
    onOpen: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onPickRecent: (String) -> Unit,
    strings: UiStrings
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainer,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Box {
            // 카드 안쪽 위의 빛무리: 입력칸이 화면의 주인공처럼 보이게 한다.
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(Coral400.copy(alpha = 0.14f), Color.Transparent),
                                center = Offset(size.width * 0.85f, 0f),
                                radius = size.width * 0.85f
                            )
                        )
                    }
            )
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = strings.urlLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = strings.urlPlaceholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onOpen() }),
                    trailingIcon = {
                        if (url.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onClear),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = strings.clearInput,
                                    tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.outlineVariant,
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickChip(label = strings.paste, onClick = onPaste)
                    if (url.isNotBlank()) {
                        QuickChip(
                            label = strings.clearInput,
                            onClick = onClear,
                            icon = Icons.Filled.Close
                        )
                    }
                }

                if (recent.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.recentLinks,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 4.dp)
                    ) {
                        items(items = recent.take(6), key = { it.url }) { item ->
                            QuickChip(
                                label = item.title.ifBlank { hostOf(item.url).ifBlank { item.url } },
                                onClick = { onPickRecent(item.url) },
                                modifier = Modifier.widthIn(max = 190.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                OpenButton(
                    loading = loading,
                    openLabel = strings.open,
                    openingLabel = strings.opening,
                    onOpen = onOpen
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = strings.openHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** 그라데이션을 입힌 큰 열기 버튼. 누르면 살짝 줄어들고, 여는 동안에는 진행 표시가 돈다. */
@Composable
private fun OpenButton(
    loading: Boolean,
    openLabel: String,
    openingLabel: String,
    onOpen: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, pressedScale = 0.975f)
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .scale(scale)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(colors.primary, colors.secondary.copy(alpha = 0.95f))
                )
            )
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = !loading,
                onClick = onOpen
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = openingLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onPrimary
                )
            } else {
                Text(
                    text = openLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onPrimary
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ErrorLine(message: String, onRetry: () -> Unit, retryLabel: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.errorContainer.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = retryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.error,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun RecentList(
    items: List<ReaderPositionStore.RecentChapter>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.AutoMirrored.Filled.List,
            title = strings.emptyRecentTitle,
            body = strings.emptyRecentBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            val total = item.total.coerceAtLeast(0)
            val current = (item.index + 1).coerceAtMost(if (total > 0) total else item.index + 1)
            val fraction = if (total > 0) current.toFloat() / total.toFloat() else 0f
            ChapterCard(
                title = item.title,
                subtitle = "${pageCounter(current, total)} · ${relativeTime(item.updatedAt, strings)}",
                seed = item.url,
                fraction = fraction,
                badgeText = strings.continueReading,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

@Composable
private fun FavoriteList(
    items: List<FavoritesStore.Favorite>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.Favorite,
            title = strings.emptyFavoriteTitle,
            body = strings.emptyFavoriteBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            ChapterCard(
                title = item.title,
                subtitle = hostOf(item.url).ifBlank { item.url },
                seed = item.url,
                fraction = null,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

@Composable
private fun LibraryList(
    items: List<FavoritesStore.LibraryEntry>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.Home,
            title = strings.emptyLibraryTitle,
            body = strings.emptyLibraryBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            val badge = if (item.finished) strings.finished else strings.reading
            val time = if (item.lastReadAt > 0L) relativeTime(item.lastReadAt, strings) else ""
            ChapterCard(
                title = item.title,
                subtitle = listOf(badge, time).filter { it.isNotBlank() }.joinToString(" · "),
                seed = item.url,
                fraction = null,
                badgeText = if (item.finished) badge else null,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

/**
 * 저장된 화(오프라인 보관함) 목록. 제목·장수·용량·저장 시각을 보여 주고,
 * 탭하면 그 화를 저장본에서 바로 열고(오프라인 우선), ✕는 받아 둔 이미지를 지운다.
 */
@Composable
private fun OfflineList(
    items: List<DownloadedChapterSummary>,
    onOpen: (String) -> Unit,
    onDelete: (DownloadedChapterSummary) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = AppGlyphs.Download,
            title = strings.emptyOfflineTitle,
            body = strings.emptyOfflineBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            val parts = listOf(
                strings.chapterPages.format(item.pageCount),
                formatBytes(item.totalBytes),
                relativeTime(item.savedAtMillis, strings)
            )
            ChapterCard(
                title = item.title.ifBlank { hostOf(item.url).ifBlank { item.url } },
                subtitle = parts.joinToString(" · "),
                seed = item.url,
                fraction = null,
                badgeText = strings.offlineBadge,
                onOpen = { onOpen(item.url) },
                onRemove = { onDelete(item) }
            )
        }
    }
}

/**
 * 목록 한 줄. 왼쪽 표지 자리(제목 첫 글자 + 주소에서 뽑은 색), 제목·부제, 진행률, 지우기 버튼.
 * 카드 전체가 44dp 이상 터치 영역이고, 누르면 살짝 줄어드는 피드백을 준다.
 */
@Composable
private fun ChapterCard(
    title: String,
    subtitle: String,
    seed: String,
    fraction: Float?,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    badgeText: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressScale = rememberPressScale(interaction, pressedScale = 0.978f)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .scale(pressScale)
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onOpen
            ),
        shape = shape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Thumbnail(seed = seed, title = title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (badgeText != null) {
                        InfoPill(
                            text = badgeText,
                            contentColor = colors.primary,
                            containerColor = colors.primary.copy(alpha = 0.14f)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (fraction != null) {
                    Spacer(Modifier.height(8.dp))
                    ProgressLine(fraction = fraction)
                }
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = strings.delete,
                    tint = colors.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/** 표지 자리. 주소 해시로 색을 골라 작품마다 다른 색을 갖게 하고, 제목 첫 글자를 얹는다. */
@Composable
private fun Thumbnail(seed: String, title: String) {
    val shape = RoundedCornerShape(16.dp)
    val monogram = title.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(shape)
            .background(thumbBrush(seed)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.18f), Color.Transparent)
                    )
                )
        )
        if (monogram.isNotBlank()) {
            Text(
                text = monogram,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White.copy(alpha = 0.92f)
            )
        }
    }
}

/** 진행률 막대 + 퍼센트. */
@Composable
private fun ProgressLine(fraction: Float) {
    val colors = MaterialTheme.colorScheme
    val safe = fraction.coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { safe },
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape),
            color = colors.primary,
            trackColor = colors.surfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${(safe * 100f).roundToInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

/** 주소에서 사이트 이름만 뽑는다(즐겨찾기 목록의 부제). */
private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")

/** 주소 해시로 고르는 표지 색. 같은 작품은 늘 같은 색을 갖는다. */
private fun thumbBrush(seed: String): Brush {
    val palette = listOf(Coral400, Amber300, Teal300, Coral300, Coral500)
    val hash = seed.hashCode() and 0x7fffffff
    val first = palette[hash % palette.size]
    val second = palette[(hash / 7 + 2) % palette.size]
    return Brush.linearGradient(listOf(first, second))
}
