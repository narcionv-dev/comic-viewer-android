package com.kkabi.comicviewer.ui.basic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.displayText
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import kotlinx.coroutines.flow.distinctUntilChanged

private val Background = Color(0xFF101014)
private val SurfaceText = Color(0xFFE8E8EE)
private val MutedText = Color(0xFF9A9AA8)

/**
 * 기본 동작 화면: 주소를 넣으면 이미지가 세로로 이어지고, 위치가 자동 저장된다.
 *
 * 까바(ui) 파트가 이 화면을 세로 웹툰/가로 1·2장 뷰어, 90도 회전, 상·하단 바 숨김,
 * 즐겨찾기·최근기록·보관함 화면으로 교체하면 된다. [ReaderViewModel]의 state와 함수만 쓰면 된다.
 */
@Composable
fun BasicReaderScreen(vm: ReaderViewModel = viewModel()) {
    val state = vm.state
    val strings = LocalStrings.current
    val listState = rememberLazyListState()

    // 화가 바뀌면 저장된 위치로 이동하고, 스크롤할 때마다 위치를 저장한다.
    LaunchedEffect(state.chapter?.url) {
        val chapter = state.chapter ?: return@LaunchedEffect
        val saved = vm.loadPosition(chapter.url)
        if (saved != null && saved.index in chapter.images.indices) {
            listState.scrollToItem(saved.index)
        }
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                vm.savePosition(chapter.url, chapter.title, index, chapter.images.size)
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .systemBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.urlInput,
                onValueChange = { vm.onUrlChange(it) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("만화 페이지 주소") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { vm.load() })
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.load() }, enabled = !state.loading) {
                Text(if (state.loading) "여는 중" else "열기")
            }
        }

        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        state.error?.let { error ->
            Text(
                text = error.displayText(strings),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        val chapter = state.chapter
        if (chapter != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = chapter.title,
                    color = SurfaceText,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${chapter.pageCount}장",
                    color = MutedText,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(chapter.images) { index, image ->
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(image.url)
                            .setHeader("Referer", image.referer)
                            .setHeader("User-Agent", ComicExtractor.UA)
                            .crossfade(120)
                            .build(),
                        contentDescription = "${index + 1}페이지",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { vm.openPrev() }, enabled = chapter.hasPrev) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            Text("이전화")
                        }
                        TextButton(onClick = { vm.openNext() }, enabled = chapter.hasNext) {
                            Text("다음화")
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { vm.openPrev() }, enabled = chapter.hasPrev) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Text("이전")
                }
                IconButton(onClick = { vm.reload() }, enabled = !state.loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = "새로고침")
                }
                TextButton(onClick = { vm.openNext() }, enabled = chapter.hasNext) {
                    Text("다음")
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                }
            }
        } else if (!state.loading) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "주소를 넣고 열기를 누르면 바로 볼 수 있어요.",
                    color = MutedText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
