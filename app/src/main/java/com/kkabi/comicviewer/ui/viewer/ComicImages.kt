package com.kkabi.comicviewer.ui.viewer

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** 이미지 요청에 붙이는 Accept 헤더. 서버가 webp·avif를 주면 전송량이 줄어 실패도 줄어든다. */
private const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

/** 일시적 실패를 다시 시도하는 횟수(처음 요청 + 2회). */
private const val MAX_RETRIES = 2

/**
 * 이미지 디스크 캐시 상한(80MB).
 *
 * Coil 기본값(디스크의 2%)은 기기마다 너무 작거나 커서, 만화 이미지를 한 화씩 넘길 때
 * 캐시가 금방 밀리거나 오래 남았다. 상한을 정해 두면 읽는 동안에는 충분히 재사용되고,
 * 그 이상은 Coil이 오래된 것부터 스스로 지운다(앱 내부 저장소의 오프라인 저장 화는
 * `filesDir/downloaded_chapters/`라 이 캐시와 별개로 남는다).
 */
private const val MAX_DISK_CACHE_BYTES = 80L * 1024L * 1024L

/** 첫 재시도 전에 쉬는 시간. 재시도마다 두 배로 늘린다(0.4초 → 0.8초). */
private const val FIRST_BACKOFF_MS = 400L

/**
 * 만화 이미지 전용 Coil 로더.
 *
 * Coil 기본 클라이언트는 연결·읽기 타임아웃이 10초 남짓이고 재시도가 없어서, 이미지 서버가
 * 잠깐 느려지거나 5xx를 한 번 돌려주면 그 이미지가 그대로 실패했다("가끔 이미지를 못 읽는" 증상).
 * 여기서는
 * - 연결 20초·읽기 30초로 넉넉히 잡고,
 * - 일시적 네트워크 오류와 5xx·429·408 응답을 두 번까지(0.4초 → 0.8초) 다시 시도하며,
 * - 이미지 형식을 알리는 Accept 헤더를 붙인다.
 *
 * 앱 전체가 같은 로더 하나를 쓰도록 [install]로 Coil 전역 로더에 한 번만 꽂는다([com.kkabi.comicviewer.ui.ComicViewerApp] 참고).
 * core의 `ComicExtractor`가 쓰는 클라이언트는 건드리지 않는다(회차 HTML 수집은 core 몫).
 */
object ComicImages {

    @Volatile
    private var installed: ImageLoader? = null

    /**
     * 화면([ChapterImage])과 리더 프리로더([ReaderImagePreloader])가 함께 쓰는 Coil 로더.
     * [install] 전이면 Coil 전역 로더(기본)를 돌려준다. Activity 대신 applicationContext만 쓴다.
     */
    fun imageLoader(context: Context): ImageLoader =
        installed ?: Coil.imageLoader(context.applicationContext)

    /** Coil 전역 로더로 한 번만 설치한다. 이미 설치돼 있으면 그대로 둔다. */
    fun install(context: Context) {
        if (installed != null) return
        synchronized(this) {
            if (installed != null) return
            val loader = build(context.applicationContext)
            Coil.setImageLoader(loader)
            installed = loader
        }
    }

    private fun build(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .okHttpClient(
                OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(20, TimeUnit.SECONDS)
                    .callTimeout(75, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .addInterceptor(ImageAcceptInterceptor())
                    .addInterceptor(TransientRetryInterceptor())
                    .build()
            )
            .diskCache(
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve(DISK_CACHE_DIR))
                    .maxSizeBytes(MAX_DISK_CACHE_BYTES)
                    .build()
            )
            .crossfade(120)
            // 서버가 no-store를 보내도 받아 둔 이미지는 다시 쓴다(읽는 동안 같은 이미지를 또 받지 않도록).
            .respectCacheHeaders(false)
            .build()

    /** 이미지 캐시 폴더 이름(`cacheDir` 아래). */
    private const val DISK_CACHE_DIR = "image_cache"
}

/** 이미지 형식을 알려 주는 Accept 헤더를 붙인다. */
private class ImageAcceptInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(
            chain.request().newBuilder()
                .header("Accept", IMAGE_ACCEPT)
                .build()
        )
}

/**
 * 일시적인 실패(연결 끊김·타임아웃·5xx·429)는 잠깐 쉬었다가 다시 보낸다.
 * 인증서 오류처럼 다시 해도 결과가 같은 실패는 그대로 돌려준다.
 */
private class TransientRetryInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var attempt = 0
        while (true) {
            val response = try {
                chain.proceed(chain.request())
            } catch (error: IOException) {
                if (attempt >= MAX_RETRIES || !error.isTransient()) throw error
                if (!waitBeforeRetry(chain, attempt)) throw error
                attempt++
                continue
            }
            if (attempt < MAX_RETRIES && response.isTransientFailure()) {
                response.close()
                if (!waitBeforeRetry(chain, attempt)) throw IOException("이미지 요청이 취소됐어요")
                attempt++
                continue
            }
            return response
        }
    }
}

/** 응답 코드만 보고 다시 시도할 만한 실패인지 판단한다. */
private fun Response.isTransientFailure(): Boolean =
    code == 408 || code == 429 || code in 500..599

/** 네트워크 오류 중 잠깐 기다리면 풀릴 만한 것인지. */
private fun IOException.isTransient(): Boolean = when (this) {
    is SocketTimeoutException -> true
    is ConnectException -> true
    is SocketException -> true
    is InterruptedIOException -> true
    is UnknownHostException -> true
    is SSLException -> false
    else -> true
}

/** 재시도 전 대기. 요청이 취소됐으면 false를 돌려준다. */
private fun waitBeforeRetry(chain: Interceptor.Chain, attempt: Int): Boolean {
    val call = chain.call()
    if (call.isCanceled()) return false
    return try {
        Thread.sleep(FIRST_BACKOFF_MS shl attempt)
        !call.isCanceled()
    } catch (error: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }
}
