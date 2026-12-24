package com.kkabi.comicviewer.download

import android.graphics.BitmapFactory
import com.kkabi.comicviewer.core.download.ImageDecodeVerifier
import java.io.File

/**
 * 기기에서 실제로 디코딩 가능한 이미지인지 확인한다.
 *
 * `inJustDecodeBounds = true`로 **헤더만** 읽어 크기(가로·세로)를 얻으므로 이미지를 메모리에 올리지 않는다
 * (대형 만화 이미지에서도 OOM 없음). BitmapFactory가 이 형식을 모르면(일부 AVIF·HEIC) 매직바이트
 * 검사로 넘어간다.
 */
object AndroidImageDecodeVerifier : ImageDecodeVerifier {

    override fun canDecode(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val boundsOk = runCatching {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outWidth > 0 && options.outHeight > 0
        }.getOrDefault(false)
        if (boundsOk) return true
        return ImageDecodeVerifier.MagicBytes.canDecode(file)
    }
}
