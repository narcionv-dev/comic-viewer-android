package com.kkabi.comicviewer.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.library.LibraryFilterState
import com.kkabi.comicviewer.ui.components.rememberPressScale
import com.kkabi.comicviewer.ui.i18n.LibraryUiStrings

/**
 * P2-2 보관함 검색·필터·정렬 막대.
 *
 * 위에서부터:
 * 1. **검색창** — 제목·작가 실시간 검색. 값이 있으면 오른쪽에 지우기(×) 버튼.
 * 2. **읽음 상태 필터 칩** — 전체 · 안 읽음 · 읽음 · 읽는 중 · 완결 (하나만 선택)
 * 3. **토글 칩 + 정렬** — 다운로드 완료 · 즐겨찾기(각각 켜고 끄기) | 최근 읽은 순 · 제목 순 (하나만 선택)
 * 4. **결과 요약** — "전체 N · 표시 M" + 필터가 걸려 있으면 「필터 초기화」
 *
 * 화면 계산은 순수 모델 [LibraryUiModel]에 맡기고, 이 파일은 그리기와 접근성 semantics만 맡는다.
 * 검색어 입력칸의 값은 [queryInput]으로만 바꾸고(상태는 디바운스 뒤 [onQueryChange]로 적용),
 * 필터·정렬 칩은 누르는 즉시 [onStateChange]로 새 [LibraryFilterState]를 넘긴다.
 */
@Composable
fun LibraryFilterBar(
    state: LibraryFilterState,
    queryInput: String,
    summary: String,
    onQueryInputChange: (String) -> Unit,
    onStateChange: (LibraryFilterState) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current

    Column(modifier = modifier.fillMaxWidth()) {
        // 1. 검색창(제목·작가)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surface.copy(alpha = 0.6f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.7f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = LibraryUiStrings.searchLabel }
                ) {
                    if (queryInput.isEmpty()) {
                        Text(
                            text = LibraryUiStrings.searchPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = queryInput,
                        onValueChange = onQueryInputChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = LibraryUiStrings.searchLabel },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                    )
                }
                if (queryInput.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable { onQueryInputChange("") }
                            .semantics { contentDescription = LibraryUiStrings.clearSearch },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = LibraryUiStrings.clearSearch,
                            tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 2. 읽음 상태 필터 칩
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .semantics { contentDescription = LibraryUiStrings.readFilterGroupDescription },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryUiModel.readFilterChips(state).forEach { chip ->
                LibraryFilterChip(
                    label = chip.label,
                    active = chip.selected,
                    description = LibraryUiStrings.filterDescription(chip.label),
                    onClick = { onStateChange(LibraryUiModel.withReadFilter(state, chip.filter)) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // 3. 토글 칩 + 정렬 선택
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.semantics { contentDescription = LibraryUiStrings.toggleGroupDescription },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibraryUiModel.toggleChips(state).forEach { chip ->
                    LibraryFilterChip(
                        label = chip.label,
                        active = chip.selected,
                        description = LibraryUiStrings.filterDescription(chip.label),
                        onClick = { onStateChange(LibraryUiModel.withToggle(state, chip.toggle)) }
                    )
                }
            }
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(18.dp)
                    .background(colors.outlineVariant)
            )
            Row(
                modifier = Modifier.semantics { contentDescription = LibraryUiStrings.sortGroupDescription },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibraryUiModel.sortChips(state).forEach { chip ->
                    LibraryFilterChip(
                        label = chip.label,
                        active = chip.selected,
                        description = LibraryUiStrings.sortDescription(chip.label),
                        onClick = { onStateChange(LibraryUiModel.withSort(state, chip.sort)) }
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // 4. 결과 요약 + 필터 초기화
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = summary,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = summary },
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (LibraryUiModel.filterActive(state)) {
                TextButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .semantics { contentDescription = LibraryUiStrings.resetFilters }
                ) {
                    Text(
                        text = LibraryUiStrings.resetFilters,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * 보관함 필터/정렬 칩 하나. 선택되면 채워지고 아니면 테두리만 남는다.
 * TalkBack에는 [description]과 선택 상태([LibraryUiStrings.chipState])를 함께 알린다.
 */
@Composable
fun LibraryFilterChip(
    label: String,
    active: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressScale = rememberPressScale(interaction, pressedScale = 0.95f)
    val container by animateColorAsState(
        targetValue = if (active) colors.primary else colors.surfaceVariant.copy(alpha = 0.5f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "libraryChipBg"
    )
    val content by animateColorAsState(
        targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "libraryChipFg"
    )
    Surface(
        modifier = modifier
            .heightIn(min = 36.dp)
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .semantics {
                this.selected = active
                contentDescription = description
                stateDescription = LibraryUiStrings.chipState(active)
            },
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (active) null else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.7f))
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 검색·필터 결과가 0건일 때 보여 주는 빈 상태.
 * 안내 문구와 함께 「필터 초기화」 버튼을 커다랗게(44dp 이상) 둔다.
 */
@Composable
fun LibraryEmptyResultView(
    empty: LibraryEmptyResult,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainer,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = LibraryUiStrings.emptyResultIconDescription,
                    tint = colors.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = empty.title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { contentDescription = empty.title }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = empty.body,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (empty.visible) {
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onReset,
                shape = CircleShape,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = empty.resetLabel }
            ) {
                Text(
                    text = empty.resetLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
