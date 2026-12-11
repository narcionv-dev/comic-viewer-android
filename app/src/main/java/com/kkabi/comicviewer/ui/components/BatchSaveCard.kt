package com.kkabi.comicviewer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import com.kkabi.comicviewer.ui.viewer.BatchSaveCounts
import com.kkabi.comicviewer.ui.viewer.BatchSaveView

/**
 * 회차 묶음 저장(5·10·20·50·100화) 카드.
 *
 * - 아무 것도 받지 않을 때: "5화"·"10화"·"20화"·"50화"·"100화" 버튼(세 개씩 두 줄)
 * - 받는 중: "준비 중" 또는 "3/5화 · 원피스 12화" + 진행률 + `41/98장`·`2화 남음` + 취소
 * - 끝났을 때: "5화 중 3화 저장 · 2화 실패" + 실패 목록 + 다시 받기·닫기
 *
 * 만화 뷰어 하단 바와 소설 리더 하단 바가 같은 카드를 쓴다. 두 화면 모두 어두운 HUD 위에 얹으므로
 * 색은 HUD 고정값을 쓴다(읽기 배경 테마와 상관없이 같은 모습).
 */
@Composable
fun BatchSaveCard(
    view: BatchSaveView,
    counts: BatchSaveCounts,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = HudScrim,
        border = BorderStroke(1.dp, HudOutline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            when {
                view.running -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = view.progressText,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        BatchTextButton(label = strings.downloadCancel, onClick = onCancel)
                    }
                    Spacer(Modifier.height(6.dp))
                    val percent = view.percent
                    if (percent == null) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = Coral400,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { percent.coerceIn(0, 100) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = Coral400,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    }
                    // 지금 화의 이미지 진행("41/98장")과 남은 화 수("2화 남음").
                    // 작은 막대는 지금 화 안에서만 얼마나 받았는지 보여 준다(전체 막대와 따로).
                    if (view.imagesText != null || view.remainingText != null) {
                        Spacer(Modifier.height(5.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val imagesText = view.imagesText
                            if (imagesText != null) {
                                Text(
                                    text = imagesText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1
                                )
                                view.imagePercent?.let { imagePercent ->
                                    Spacer(Modifier.width(6.dp))
                                    LinearProgressIndicator(
                                        progress = { imagePercent.coerceIn(0, 100) / 100f },
                                        modifier = Modifier
                                            .width(46.dp)
                                            .height(3.dp)
                                            .clip(CircleShape),
                                        color = Color.White.copy(alpha = 0.85f),
                                        trackColor = Color.White.copy(alpha = 0.18f)
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            view.remainingText?.let { remaining ->
                                Text(
                                    text = remaining,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.55f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    view.stoppedReason?.let { reason ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.batchStopped.format(reason),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB4AB),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = view.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = 2
                    )
                }

                view.resultText != null -> {
                    Text(
                        text = view.resultText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    view.stoppedReason?.let { reason ->
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = strings.batchStopped.format(reason),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB4AB),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (view.failedTitles.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${strings.batchFailedTitle}: ${view.failedTitles.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (view.showRetry) {
                            BatchTextButton(label = strings.batchRetryFailed, onClick = onRetry)
                            Spacer(Modifier.width(4.dp))
                        }
                        if (view.showDismiss) {
                            BatchTextButton(label = strings.batchDismiss, onClick = onDismiss)
                        }
                    }
                }

                else -> {
                    Text(
                        text = strings.batchSaveTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1
                    )
                    Spacer(Modifier.height(6.dp))
                    // 320dp 좁은 화면에서도 넘치지 않게 세 개씩 끊어 두 줄로 그린다(5·10·20화 / 50·100화).
                    counts.rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            row.forEach { option ->
                                BatchCountChip(
                                    label = option.label,
                                    onClick = { onStart(option.count) }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = view.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = 2
                    )
                }
            }
        }
    }
}

/** 묶음 저장 바의 화 수 버튼(5화·10화·20화·50화·100화). 터치 영역은 44dp 이상으로 둔다. */
@Composable
private fun BatchCountChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(Coral400.copy(alpha = 0.92f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A0B05),
            maxLines = 1
        )
    }
}

/** 묶음 저장 바의 글자 버튼(취소·다시 받기·닫기). 터치 높이는 40dp 이상으로 둔다. */
@Composable
private fun BatchTextButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
