package com.kkabi.comicviewer.ui.share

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.export.NovelShareFormat
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.ShareStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.Teal300

/**
 * 소설 공유 형식을 고르는 창(모달 다이얼로그).
 *
 * 「저장됨」의 폴더·회차에서 공유를 누르면 뜬다. 고르면 바로 파일을 만들어 공유 시트를 연다.
 * 두 형식 모두 **기기 저장(SAF)과 별개**이고, 앱 캐시에 만들어 Quick Share·카카오톡 등으로 보낸다.
 *
 * - `TXT`: 글자만 있는 파일. 어디서나 열린다(메모장·메신저 미리보기).
 * - `EPUB`: 전자책 표준. 리디·교보·애플 책·칼리버에서 목차와 함께 열린다.
 */
@Composable
fun NovelShareFormatDialog(
    chapterCount: Int,
    onPick: (NovelShareFormat) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ShareStrings.shareFormatTitle) },
        text = {
            Column {
                Text(
                    text = ShareStrings.shareFormatHint.format(chapterCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                ShareFormatRow(
                    format = NovelShareFormat.TXT,
                    title = ShareStrings.shareFormatTxt,
                    body = ShareStrings.shareFormatTxtBody,
                    onClick = { onPick(NovelShareFormat.TXT) }
                )
                Spacer(Modifier.height(8.dp))
                ShareFormatRow(
                    format = NovelShareFormat.EPUB,
                    title = ShareStrings.shareFormatEpub,
                    body = ShareStrings.shareFormatEpubBody,
                    onClick = { onPick(NovelShareFormat.EPUB) }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.close) }
        }
    )
}

/** 형식 한 칸(TXT·EPUB). 알약 제목 + 설명 한 줄, 44dp 이상 터치 영역. */
@Composable
private fun ShareFormatRow(
    format: NovelShareFormat,
    title: String,
    body: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 40.dp, height = 40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (format == NovelShareFormat.EPUB) listOf(Coral400, Teal300)
                            else listOf(Teal300, Coral400)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = format.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = androidx.compose.ui.graphics.Color.White
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 내보내기 파일을 만드는 동안 띄우는 창.
 *
 * ZIP·EPUB은 저장된 회차 전체를 읽어 쓰므로 몇 초 걸릴 수 있다. 그동안 화면이 멈춘 것처럼 보이지 않게
 * 진행 표시와 안내를 보여 준다(취소는 두지 않는다 — 곧 끝나고, 중간에 끊으면 반쯤 만든 파일만 남는다).
 */
@Composable
fun ExportProgressDialog(message: String) {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(14.dp))
                Text(text = message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    )
}
