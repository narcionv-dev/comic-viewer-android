package com.kkabi.comicviewer.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.theme.Coral400

/** 최근에 연 주소 칩 하나. 만화·소설 열기 카드가 함께 쓴다. */
data class UrlChip(val label: String, val url: String)

/**
 * 주소를 넣는 히어로 카드.
 *
 * 붙여넣기·지우기 칩과 최근에 연 주소 칩을 함께 두어, 손가락 두 번이면 다시 읽던 작품으로 돌아간다.
 * 만화 탭은 "만화 주소·열기", 소설 탭은 "소설 주소·소설로 열기"로 문구만 바꿔 같은 카드를 쓴다
 * (좁은 화면에서도 넘치지 않도록 칩 줄은 가로 스크롤이다).
 */
@Composable
fun UrlOpenCard(
    url: String,
    loading: Boolean,
    recent: List<UrlChip>,
    onUrlChange: (String) -> Unit,
    onOpen: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onPickRecent: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = LocalStrings.current.urlLabel,
    placeholder: String = LocalStrings.current.urlPlaceholder,
    openLabel: String = LocalStrings.current.open,
    openingLabel: String = LocalStrings.current.opening,
    recentLabel: String = LocalStrings.current.recentLinks,
    hint: String = LocalStrings.current.openHint
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                    text = label,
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
                            text = placeholder,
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
                        text = recentLabel,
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
                                label = item.label,
                                onClick = { onPickRecent(item.url) },
                                modifier = Modifier.widthIn(max = 190.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                OpenButton(
                    loading = loading,
                    openLabel = openLabel,
                    openingLabel = openingLabel,
                    onOpen = onOpen
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = hint,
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

/**
 * 홈 위쪽의 오류 한 줄. [retryLabel]을 누르면 [onRetry].
 *
 * [secondaryLabel]과 [onSecondary]를 주면 그 아래에 다른 길(예: 「브라우저로 열기」)을 하나 더 둔다.
 * 자동 추출이 안 되는 사이트에서 안내만 남아 막다른 길이 되지 않게 한다.
 */
@Composable
fun ErrorLine(
    message: String,
    onRetry: () -> Unit,
    retryLabel: String,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.errorContainer.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        .heightIn(min = 44.dp)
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
            if (secondaryLabel != null && onSecondary != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSecondary)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.error
                    )
                }
            }
        }
    }
}
