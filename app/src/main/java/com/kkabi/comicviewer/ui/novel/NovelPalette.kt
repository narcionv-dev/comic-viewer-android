package com.kkabi.comicviewer.ui.novel

import androidx.compose.ui.graphics.Color
import com.kkabi.comicviewer.ui.theme.Ink100
import com.kkabi.comicviewer.ui.theme.Ink400
import com.kkabi.comicviewer.ui.theme.Ink700
import com.kkabi.comicviewer.ui.theme.Ink900
import com.kkabi.comicviewer.ui.theme.Paper300
import com.kkabi.comicviewer.ui.theme.Paper50
import com.kkabi.comicviewer.ui.theme.PaperInk
import com.kkabi.comicviewer.ui.theme.PaperInkSoft

/**
 * 소설 읽기 배경의 색 한 벌.
 *
 * 본문만 배경 테마를 따르고, 위아래 HUD는 만화 뷰어와 같은 어두운 유리를 그대로 쓴다
 * (밝은 종이 위에서도 바가 또렷하게 보이게).
 */
data class NovelPalette(
    val background: Color,
    val content: Color,
    val secondary: Color,
    val divider: Color
)

fun NovelTheme.palette(): NovelPalette = when (this) {
    NovelTheme.LIGHT -> NovelPalette(
        background = Paper50,
        content = PaperInk,
        secondary = PaperInkSoft,
        divider = Paper300
    )

    NovelTheme.SEPIA -> NovelPalette(
        background = Color(0xFFF3E5C9),
        content = Color(0xFF3A2C1C),
        secondary = Color(0xFF6E5B42),
        divider = Color(0xFFE0CFAF)
    )

    NovelTheme.DARK -> NovelPalette(
        background = Ink900,
        content = Ink100,
        secondary = Ink400,
        divider = Ink700
    )
}
