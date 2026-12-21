package com.kkabi.comicviewer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 알약이 미끄러지는 탭. 선택이 바뀌면 스프링 애니메이션으로 알약이 따라간다.
 *
 * 홈의 최근 기록·즐겨찾기·보관함 전환처럼 "같은 자리의 여러 목록"을 바꿀 때 쓴다.
 * [counts]를 주면 라벨 옆에 목록 개수를 작게 붙인다(0이면 흐리게).
 * 탭이 4개처럼 많을 때는 [compact]로 글자를 한 단계 줄여 좁은 화면(320dp)에서도 라벨이 잘리지 않게 한다.
 * 탭이 5개 이상이면 글자를 한 단계 더 줄이고(labelSmall), 칸이 좁으면 개수 배지를 스스로 감춘다.
 */
@Composable
fun PillTabRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    counts: List<Int>? = null,
    compact: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(colors.surfaceVariant.copy(alpha = 0.5f))
            .padding(4.dp)
    ) {
        val count = labels.size.coerceAtLeast(1)
        val itemWidth = maxWidth / count
        // 칸이 좁으면(5개 탭을 320dp에 넣으면) 라벨이 먼저 보이도록 개수 배지를 감춘다.
        val showCounts = counts != null && itemWidth >= 70.dp
        // 5개 이상이면 글자를 한 단계 줄이고, 칸이 60dp보다 좁으면 간격까지 줄여 라벨이 잘리지 않게 한다.
        val labelStyle = when {
            labels.size >= 5 -> MaterialTheme.typography.labelSmall.copy(
                fontSize = if (itemWidth < 60.dp) 10.sp else 11.sp,
                letterSpacing = 0.sp
            )

            compact -> MaterialTheme.typography.labelMedium
            else -> MaterialTheme.typography.labelLarge
        }
        val offset by animateDpAsState(
            targetValue = itemWidth * selectedIndex.coerceIn(0, count - 1),
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "tabPill"
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(itemWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        listOf(colors.primary, colors.secondary.copy(alpha = 0.92f))
                    )
                )
        )
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    label = "tabText"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = null
                        ) { onSelect(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            color = textColor,
                            style = labelStyle,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        val badge = if (showCounts) counts?.getOrNull(index) else null
                        if (badge != null && badge > 0) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = badge.toString(),
                                color = textColor.copy(alpha = if (selected) 0.85f else 0.55f),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 설정에서 쓰는 알약 선택지. [columns]개씩 줄지어 놓고, 고른 것만 채운다.
 */
@Composable
fun <T> PillChoiceGrid(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 2,
    label: (T) -> String
) {
    val colors = MaterialTheme.colorScheme
    val rows = options.chunked(columns)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { option ->
                    val active = option == selected
                    val container by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.surfaceVariant.copy(alpha = 0.5f),
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                        label = "pillChoiceBg"
                    )
                    val content by animateColorAsState(
                        targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                        label = "pillChoiceFg"
                    )
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { onSelect(option) }
                            .semantics { this.selected = active },
                        shape = RoundedCornerShape(50),
                        color = container,
                        contentColor = content,
                        border = if (active) null else BorderStroke(1.dp, colors.outlineVariant)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label(option),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 설정 시트의 작은 제목. 앞에 짧은 포인트 선을 둬 구역이 눈에 들어오게 한다. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 12.dp)
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.85f))
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurfaceVariant
        )
    }
}

/** 현재/전체 페이지를 보여 주는 둥근 알약. */
@Composable
fun PagePill(
    text: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (emphasized) colors.primary else colors.surfaceVariant,
        contentColor = if (emphasized) colors.onPrimary else colors.onSurfaceVariant
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * 목록이 비었을 때 보여 주는 안내. 은은한 빛무리 + 아이콘 + 제목 + 두 줄 설명으로 여백을 정돈한다.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            listOf(colors.primary.copy(alpha = 0.20f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainer,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.size(76.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 짧은 알약 칩. 빠른 붙여넣기·지우기·최근 주소처럼 "한 번 누르면 바로 되는" 동작에 쓴다.
 * 누를 때 살짝 줄어드는 눌림 피드백과 44dp 최소 터치 높이를 준다.
 */
@Composable
fun QuickChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressScale = rememberPressScale(interaction, pressedScale = 0.94f)
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = 0.55f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "chipBg"
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "chipFg"
    )
    Surface(
        modifier = modifier
            .heightIn(min = 44.dp)
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 설정 시트 맨 위의 제목 줄. 오른쪽 닫기 버튼은 44dp 터치 영역을 지킨다. */
@Composable
fun SheetHeader(title: String, onClose: () -> Unit, closeDescription: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colors.surfaceVariant.copy(alpha = 0.6f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = closeDescription,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 켜고 끄는 설정 한 줄. 제목·설명과 스위치를 한 카드에 담는다. */
@Composable
fun ToggleRow(
    title: String,
    hint: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

/** 목록 카드의 제목 줄. 길면 말줄임으로 한 줄에 맞춘다. */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * 누르고 있는 동안 살짝 줄어드는 배율. 카드·칩에 손맛을 준다.
 * [MutableInteractionSource]는 같은 요소의 clickable에 그대로 넘겨야 한다.
 */
@Composable
fun rememberPressScale(
    interaction: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Float {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "pressScale"
    )
    return scale
}

/**
 * 아이콘 하나를 담는 44dp 원형 버튼. 뷰어 HUD처럼 어두운 배경 위에 얹을 때 쓴다.
 */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    background: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    enabled: Boolean = true,
    iconRotation: Float = 0f
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (enabled) background else background.copy(alpha = 0.25f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier
                .size(20.dp)
                .rotate(iconRotation)
        )
    }
}

/** 한 줄짜리 작은 라벨(정보·상태). 최대 폭을 넘으면 말줄임. */
@Composable
fun InfoPill(
    text: String,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
) {
    Surface(
        modifier = modifier.widthIn(max = 220.dp),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
