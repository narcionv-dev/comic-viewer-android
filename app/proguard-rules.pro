# P2-3 release R8 규칙
# release 빌드: isMinifyEnabled = true, isShrinkResources = true
# 기본 규칙: AGP proguard-android-optimize.txt (native method 유지, enum values/valueOf 유지,
#           @JavascriptInterface 메서드 유지, Parcelable CREATOR 유지 등) + 라이브러리 consumer 규칙.
#
# 감사 요약 (코드 전체 grep 기준)
# - Gson·Jackson·kotlinx.serialization 없음: JSON은 NovelJson·BackupJson·DigQueueJson·LibraryFilterState·
#   org.json(플랫폼) 수동 파서뿐이라 필드 이름으로 리플렉션하는 직렬화 모델이 없다 → 모델 keep 불필요.
# - main 코드에 Class.forName·getDeclaredField/Method·setAccessible 없음 (리플렉션은 단위 테스트
#   ApiSettingsBindingTest에만 있고 APK에 포함되지 않는다).
# - Jsoup 1.17.2: 사용하는 파싱·선택자 경로에 리플렉션/ServiceLoader 없음 → keep 불필요.
# - OkHttp 4.12.0·kotlinx-coroutines 1.8.1: JAR 안 META-INF/proguard/okhttp3.pro·coroutines.pro가 자동 적용.
# - Coil 2.7.0: coil-base에 리플렉션/ServiceLoader 없음(직접 호출) → keep 불필요.
# - androidx.graphics.path·datastore-core: JNI native 메서드/클래스 이름이 필요(native 라이브러리
#   libandroidx.graphics.path.so·libdatastore_shared_counter.so) → 아래 native keep으로 고정.
# - AndroidManifest 컴포넌트(MainActivity·DownloadService·FileProvider)는 AAPT가 자동 keep.

# 1) WebView JavaScript 브리지 — JS가 이름으로 부르는 메서드
#    현재 코드의 유일한 @JavascriptInterface는 core/parser/EphemeralWebViewDomCollector.kt의 onResult(payload)
#    (main에서 아직 호출하지 않아 R8이 미사용 클래스로 제거하지만, ui에서 연결하는 순간에도 이름이 유지되도록 규칙을 둔다)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.kkabi.comicviewer.core.parser.EphemeralWebViewDomCollector$* {
    @android.webkit.JavascriptInterface <methods>;
}

# 2) 저장 문자열(SharedPreferences·DataStore·백업 JSON·큐 JSON)에서 이름으로 복원하는 enum
#    valueOf(name)·name·entries.name을 쓰므로 enum 상수 이름을 유지한다.
#    대상: ThemeMode·AppLanguage·ReaderMode·HalfOrder·ViewerErrorCategory·ViewerErrorScope·
#          DigItemState·CountSource·LibraryReadFilter·LibrarySort·ScreenOrientationSetting 등
-keepclassmembers enum com.kkabi.comicviewer.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepnames enum com.kkabi.comicviewer.**

# 3) JNI — .so의 JNI 심볼이 클래스/메서드 이름에 묶인 라이브러리
-keepclasseswithmembernames,includedescriptorclasses class androidx.graphics.path.** {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class androidx.datastore.core.** {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class com.kkabi.comicviewer.** {
    native <methods>;
}

# 4) 진입점 — 매니페스트에 선언된 컴포넌트(리플렉션 생성 경로를 명시적으로 고정)
-keep class com.kkabi.comicviewer.MainActivity { *; }
-keep class com.kkabi.comicviewer.download.DownloadService { *; }

# 5) R8 크래시 스택을 mapping.txt로 추적하기 쉽도록 줄번호·소스 파일 이름 유지
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 6) 일본어 만화 OCR·온디바이스 번역 (ML Kit Text Recognition Japanese · ML Kit Translate)
#    - OCR: com.google.mlkit:text-recognition-japanese 16.0.1 (번들 모델, libmlkit_google_ocr_pipeline.so)
#      → com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions + TextRecognition.getClient(...)
#    - 번역: com.google.mlkit:translate 17.0.3 (libtranslate_jni.so) + RemoteModelManager(모델 설치 확인·삭제)
#    - ML Kit 내부는 리플렉션·JNI·ServiceLoader(Registrar)·생성 proto 필드를 쓰므로 관련 클래스와
#      멤버를 이름 그대로 유지한다. AAR가 제공하는 consumer 규칙 위에 안전하게 한 겹 더 둔다.
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.nl.translate.** { *; }
-keep class com.google.mlkit.common.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
-keep class com.google.mlkit.vision.text.japanese.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class com.google.mlkit.** {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class com.google.android.gms.internal.mlkit_** {
    native <methods>;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_**
-dontwarn com.google.firebase.**
-dontwarn com.google.android.datatransport.**
-dontwarn org.checkerframework.**
