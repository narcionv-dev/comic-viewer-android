package com.kkabi.comicviewer.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * 내보내기 파일(ZIP·TXT·EPUB)을 **시스템 공유 시트**로 넘긴다.
 *
 * 삼성 폰에서는 이 시트에 **Quick Share**가 함께 떠서, 고르면 그대로 근처 기기·연락처로 보낼 수 있다.
 * 카카오톡·드라이브·메일도 같은 시트에 있으므로 따로 앱을 고르게 하지 않는다.
 *
 * 파일은 앱 캐시(`cacheDir/share_exports/`)에 있고, 그 경로만 [FileProvider]로 열어 준다
 * (매니페스트 `androidx.core.content.FileProvider`, authority `${applicationId}.fileprovider`).
 * 받는 앱에는 **읽기 권한만** 잠깐 준다(`FLAG_GRANT_READ_URI_PERMISSION`).
 *
 * `ClipData`를 함께 넣는 이유: 일부 공유 대상(특히 Quick Share·갤러리)이 `EXTRA_STREAM`만으로는
 * 주소를 못 받아 "공유할 파일이 없습니다"로 끝나는 경우가 있어, 두 길로 함께 넘긴다.
 */
object QuickShare {

    /** FileProvider authority. 매니페스트의 `${applicationId}.fileprovider`와 같은 값이다. */
    fun authority(context: Context): String = context.packageName + ".fileprovider"

    /** 공유할 파일의 `content://` 주소. */
    fun uriOf(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, authority(context), file)

    /**
     * 공유 시트를 연다.
     *
     * @return 시트를 띄웠으면 true. 파일이 없거나(0바이트) 띄울 앱이 없으면 false — 화면이 안내 문구를 쓴다.
     */
    fun share(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        return runCatching {
            val uri = uriOf(context, file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                // 제목·파일 이름을 함께 넘기면 메일·메신저가 제목을 채워 준다.
                putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
                putExtra(Intent.EXTRA_TITLE, file.name)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
