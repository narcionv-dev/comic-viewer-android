package com.kkabi.comicviewer.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.ShareStrings
import com.kkabi.comicviewer.ui.theme.Amber300
import com.kkabi.comicviewer.ui.theme.Coral300
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.Coral500
import com.kkabi.comicviewer.ui.theme.Teal300
import kotlin.math.roundToInt

/**
 * 목록 한 줄. 왼쪽 표지 자리(제목 첫 글자 + 주소에서 뽑은 색), 제목·부제, 진행률, 지우기 버튼.
 * 카드 전체가 44dp 이상 터치 영역이고, 누르면 살짝 줄어드는 피드백을 준다.
 *
 * 만화 목록(최근·즐겨찾기·보관함·저장됨)과 소설 회차 목록이 함께 쓴다.
 *
 * [onShare]를 넘기면 지우기 버튼 왼쪽에 공유 버튼이 함께 보인다(오프라인 저장본에서 Quick Share로 내보내기).
 */
@Composable
fun ChapterCard(
    title: String,
    subtitle: String,
    seed: String,
    fraction: Float?,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    badgeText: String? = null,
    modifier: Modifier = Modifier,
    onShare: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressScale = rememberPressScale(interaction, pressedScale = 0.978f)
    Surface(
        modifier = modifier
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
            if (onShare != null) {
                CardIconButton(
                    icon = Icons.Filled.Share,
                    contentDescription = ShareStrings.share,
                    onClick = onShare
                )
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

/** 카드 오른쪽의 아이콘 버튼 하나(공유 등). 44dp 터치 영역을 지킨다. */
@Composable
fun CardIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** 표지 자리. 주소 해시로 색을 골라 작품마다 다른 색을 갖게 하고, 제목 첫 글자를 얹는다. */
@Composable
fun Thumbnail(seed: String, title: String) {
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
fun ProgressLine(fraction: Float) {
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
fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")

/** 주소 해시로 고르는 표지 색. 같은 작품은 늘 같은 색을 갖는다. */
fun thumbBrush(seed: String): Brush {
    val palette = listOf(Coral400, Amber300, Teal300, Coral300, Coral500)
    val hash = seed.hashCode() and 0x7fffffff
    val first = palette[hash % palette.size]
    val second = palette[(hash / 7 + 2) % palette.size]
    return Brush.linearGradient(listOf(first, second))
}
