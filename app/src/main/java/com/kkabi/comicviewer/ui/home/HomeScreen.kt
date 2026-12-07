package com.kkabi.comicviewer.ui.home

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.EmptyState
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.i18n.relativeTime

/**
 * 보관함(홈). 위에서 만화 주소를 붙여넣어 열고, 아래 알약 탭으로 최근 기록·즐겨찾기·보관함을 오간다.
 *
 * 코어의 [ReaderPositionStore.recent]와 [FavoritesStore.favoritesFlow]·[FavoritesStore.libraryFlow]를
 * 뷰모델이 구독해 둔 값을 그대로 그리기만 한다.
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onBackground
                    )
                    Text(
                        text = strings.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                IconButton(onClick = { settingsOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = strings.settings,
                        tint = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            OpenCard(
                url = state.urlInput,
                loading = state.loading,
                onUrlChange = vm::onUrlChange,
                onOpen = { open(state.urlInput) },
                onPaste = paste,
                pasteLabel = strings.paste,
                openLabel = strings.open,
                openingLabel = strings.opening,
                urlLabel = strings.urlLabel,
                placeholder = strings.urlPlaceholder
            )

            state.error?.let { message ->
                Spacer(Modifier.height(10.dp))
                ErrorLine(message = message, onRetry = { vm.load() }, retryLabel = strings.retry)
            }

            Spacer(Modifier.height(16.dp))
            PillTabRow(
                labels = listOf(strings.tabRecent, strings.tabFavorites, strings.tabLibrary),
                selectedIndex = tab,
                onSelect = { tab = it }
            )
            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (tab) {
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

                    else -> LibraryList(
                        items = vm.library,
                        onOpen = open,
                        onRemove = { url ->
                            vm.removeFromLibrary(url)
                            notify(strings.removed)
                        }
                    )
                }
            }

            Text(
                text = strings.libraryHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    if (settingsOpen) {
        HomeSettingsSheet(vm = vm, onDismiss = { settingsOpen = false })
    }
}

@Composable
private fun OpenCard(
    url: String,
    loading: Boolean,
    onUrlChange: (String) -> Unit,
    onOpen: () -> Unit,
    onPaste: () -> Unit,
    pasteLabel: String,
    openLabel: String,
    openingLabel: String,
    urlLabel: String,
    placeholder: String
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainer,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(urlLabel) },
                placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onOpen() }),
                trailingIcon = {
                    Text(
                        text = pasteLabel,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onPaste)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary
                    )
                }
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                enabled = !loading,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(openingLabel, style = MaterialTheme.typography.labelLarge)
                } else {
                    Text(openLabel, style = MaterialTheme.typography.labelLarge)
                }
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
            Text(
                text = retryLabel,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary
            )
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
            ListCard(
                title = item.title,
                subtitle = "${pageCounter(current, total)} · ${relativeTime(item.updatedAt, strings)}",
                fraction = if (total > 0) current.toFloat() / total.toFloat() else 0f,
                onClick = { onOpen(item.url) },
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
            ListCard(
                title = item.title,
                subtitle = hostOf(item.url).ifBlank { item.url },
                fraction = null,
                onClick = { onOpen(item.url) },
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
            ListCard(
                title = item.title,
                subtitle = listOf(badge, time).filter { it.isNotBlank() }.joinToString(" · "),
                fraction = null,
                badgeText = if (item.finished) badge else null,
                onClick = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

@Composable
private fun ListCard(
    title: String,
    subtitle: String,
    fraction: Float?,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    badgeText: String? = null
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainer
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (badgeText != null) {
                            Surface(
                                shape = CircleShape,
                                color = colors.tertiary.copy(alpha = 0.22f),
                                contentColor = colors.tertiary
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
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
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = LocalStrings.current.delete,
                        tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (fraction != null) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 10.dp)
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant
                )
            }
        }
    }
}

/** 주소에서 사이트 이름만 뽑는다(즐겨찾기 목록의 부제). */
private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
