package com.kkabi.comicviewer.localapi;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Firecrawl 설정·실행 UI.
 *
 * P0-3:
 * - 스위치 ON·실제 요청 직전에 외부 전송 사전 고지/동의 다이얼로그를 띄우고, 취소하면 전환·요청을 중단한다.
 *   동의는 `firecrawl_options`의 `consent_v1`에 저장하며, 설정의 「Firecrawl 외부 전송 안내」에서 다시 보거나 철회할 수 있다.
 * - 요청 스레드와 다이얼로그/WebView 수명을 분리한다. 백그라운드 스레드와 메인 핸들러 콜백은
 *   WeakReference + AtomicBoolean(open) + isShowing/isDestroyed/isFinishing 가드로 닫힌 화면의 View·Context를 만지지 않는다.
 */
final class FirecrawlUi {

    private static final String ALIAS = "clickviewer_firecrawl_key_v1";
    private static final String FILE = "firecrawl.bin";
    private static final String PREF = FirecrawlConsent.PREF;
    private static final long POLL_LIMIT_MS = 60_000L;

    private interface Decision {
        void onResult(boolean agreed);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 실제 요청 가능 여부 — 저장된 ON과 동의가 모두 있어야 참이다(동의 전 요청 0건). */
    static boolean enabled(Context c) {
        boolean stored = prefs(c).getBoolean(FirecrawlConsent.KEY_ENABLED, false);
        return FirecrawlConsent.effectivelyEnabled(stored, consented(c));
    }

    /** 스위치 상태 저장. 동의가 없으면 ON을 저장하지 않는다. */
    static void setEnabled(Context c, boolean on) {
        boolean stored = prefs(c).getBoolean(FirecrawlConsent.KEY_ENABLED, false);
        FirecrawlConsent.State next = FirecrawlConsent.onToggle(stored, consented(c), on);
        if (next.askNotice) {
            return;
        }
        prefs(c).edit().putBoolean(FirecrawlConsent.KEY_ENABLED, next.enabled).apply();
    }

    static boolean consented(Context c) {
        return prefs(c).getBoolean(FirecrawlConsent.KEY_CONSENT, false);
    }

    static void grantConsent(Context c) {
        prefs(c).edit().putBoolean(FirecrawlConsent.KEY_CONSENT, true).apply();
    }

    /** 동의 철회 — 동의를 지우고 스위치도 끈다. */
    static void revokeConsent(Context c) {
        FirecrawlConsent.State next = FirecrawlConsent.revoke();
        prefs(c).edit()
                .putBoolean(FirecrawlConsent.KEY_CONSENT, next.consent)
                .putBoolean(FirecrawlConsent.KEY_ENABLED, next.enabled)
                .apply();
    }

    static boolean hasKey(Context c) {
        return file(c).exists();
    }

    /** 키 삭제 — 키가 없으면 요청할 수 없으므로 동의도 초기화하고 스위치를 끈다. */
    static boolean deleteKey(Context c) {
        java.io.File f = file(c);
        boolean ok = !f.exists() || f.delete();
        if (ok) {
            FirecrawlConsent.State next = FirecrawlConsent.afterKeyDeleted();
            prefs(c).edit()
                    .putBoolean(FirecrawlConsent.KEY_CONSENT, next.consent)
                    .putBoolean(FirecrawlConsent.KEY_ENABLED, next.enabled)
                    .apply();
        }
        return ok;
    }

    static void addSettings(Context c, LinearLayout list) {
        final Switch use = new Switch(c);
        use.setText("Firecrawl로 열기 사용");
        use.setChecked(enabled(c));
        final boolean[] guard = {false};
        use.setOnCheckedChangeListener((v, on) -> {
            if (guard[0]) return;
            if (on && FirecrawlConsent.needsNotice(consented(c))) {
                // 동의 전에는 스위치를 켜지 않고 사전 고지를 먼저 띄운다.
                guard[0] = true;
                use.setChecked(false);
                guard[0] = false;
                showConsentDialog(c, agreed -> {
                    FirecrawlConsent.State next = FirecrawlConsent.afterToggleNotice(agreed, consented(c));
                    if (next.consent) grantConsent(c);
                    guard[0] = true;
                    use.setChecked(next.enabled);
                    guard[0] = false;
                    prefs(c).edit().putBoolean(FirecrawlConsent.KEY_ENABLED, next.enabled).apply();
                });
                return;
            }
            setEnabled(c, on);
        });
        list.addView(use);

        Button b = new Button(c);
        b.setText("Firecrawl API 키 설정");
        b.setAllCaps(false);
        list.addView(b);
        b.setOnClickListener(v -> editKey(c));

        Button notice = new Button(c);
        notice.setText(FirecrawlConsent.REVIEW_BUTTON);
        notice.setAllCaps(false);
        list.addView(notice);
        notice.setOnClickListener(v -> showNoticeReview(c, () -> {
            guard[0] = true;
            use.setChecked(enabled(c));
            guard[0] = false;
        }));
    }

    private static java.io.File file(Context c) {
        return new java.io.File(c.getNoBackupFilesDir(), FILE);
    }

    private static SecretKey secret() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            gen.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }

    static boolean saveKey(Context c, String key) {
        try {
            if (!FirecrawlCore.validKey(key)) return false;
            Cipher cp = Cipher.getInstance("AES/GCM/NoPadding");
            cp.init(Cipher.ENCRYPT_MODE, secret());
            byte[] iv = cp.getIV();
            byte[] enc = cp.doFinal(key.getBytes(StandardCharsets.UTF_8));
            java.io.File tmp = new java.io.File(c.getNoBackupFilesDir(), FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(iv.length);
                out.write(iv);
                out.write(enc);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file(c))) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String readKey(Context c) {
        try {
            if (!file(c).exists()) return "";
            byte[] all;
            try (FileInputStream in = new FileInputStream(file(c));
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] b = new byte[1024];
                int n;
                while ((n = in.read(b)) != -1) {
                    if (out.size() + n > 4096) return "";
                    out.write(b, 0, n);
                }
                all = out.toByteArray();
            }
            if (all.length < 1) return "";
            int size = all[0] & 255;
            if (size != 12 || all.length < 1 + size + 16) return "";
            Cipher cp = Cipher.getInstance("AES/GCM/NoPadding");
            cp.init(Cipher.DECRYPT_MODE, secret(), new GCMParameterSpec(128, all, 1, size));
            return new String(cp.doFinal(all, 1 + size, all.length - 1 - size), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void editKey(Context c) {
        if (!canShow(c)) return;
        EditText input = new EditText(c);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint("새 API 키 입력");
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle("Firecrawl API 키")
                .setMessage("키는 기기에 암호화해 보관합니다. 기존 키는 표시하지 않습니다. 쿡마나 회차 주소가 Firecrawl에 전달되며 이용량이 발생할 수 있습니다.")
                .setView(input)
                .setPositiveButton("저장", null)
                .setNeutralButton("키 삭제", null)
                .setNegativeButton("취소", null)
                .create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String k = input.getText().toString().trim();
                if (!FirecrawlCore.validKey(k)) {
                    input.setError("키 형식을 확인하세요.");
                    return;
                }
                if (!saveKey(c, k)) {
                    input.setError("키를 저장하지 못했습니다.");
                    return;
                }
                input.setText("");
                d.dismiss();
                Toast.makeText(c, "키를 저장했습니다.", Toast.LENGTH_SHORT).show();
            });
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                // 키 삭제는 동의 초기화 + 스위치 끔까지 한 번에 처리한다(deleteKey).
                if (!deleteKey(c)) {
                    input.setError("키 삭제에 실패했습니다.");
                    return;
                }
                input.setText("");
                d.dismiss();
            });
        });
        d.show();
    }

    /** 사전 고지 다이얼로그. 「동의하고 사용」=true, 「취소(사용 안 함)」/바깥·뒤로=취소. */
    private static void showConsentDialog(final Context c, final Decision decision) {
        if (!canShow(c)) return;
        new AlertDialog.Builder(c)
                .setTitle(FirecrawlConsent.NOTICE_TITLE)
                .setMessage(FirecrawlConsent.NOTICE_MESSAGE)
                .setPositiveButton(FirecrawlConsent.CONFIRM, (d, w) -> decision.onResult(true))
                .setNegativeButton(FirecrawlConsent.CANCEL, (d, w) -> decision.onResult(false))
                .setOnCancelListener(d -> decision.onResult(false))
                .show();
    }

    /** 설정에서 언제든 고지 문구를 다시 보고, 동의한 상태면 「동의 철회」로 초기화한다. */
    static void showNoticeReview(final Context c, final Runnable onChanged) {
        if (!canShow(c)) return;
        boolean has = consented(c);
        String message = FirecrawlConsent.NOTICE_MESSAGE + "\n\n"
                + FirecrawlConsent.CONSENT_STATUS_PREFIX + (has ? FirecrawlConsent.CONSENT_ON : FirecrawlConsent.CONSENT_OFF);
        AlertDialog.Builder b = new AlertDialog.Builder(c)
                .setTitle(FirecrawlConsent.NOTICE_TITLE)
                .setMessage(message)
                .setPositiveButton(FirecrawlConsent.CLOSE, null);
        if (has) {
            b.setNegativeButton(FirecrawlConsent.REVOKE, (d, w) -> {
                revokeConsent(c);
                if (onChanged != null) onChanged.run();
            });
        }
        b.show();
    }

    /**
     * 실제 Firecrawl 요청 시작 — 「Firecrawl로 열기」 버튼(CookViewer 등)에서 불린다.
     * 동의가 기록되지 않았으면 요청을 보내지 않고 사전 고지 다이얼로그를 먼저 띄운다.
     * 취소하면 외부 요청은 0건이다.
     */
    static void launch(final Context c, String entry) {
        String url = CookLink.episode(entry, ApiSettings.cookOrigin());
        if (url == null) {
            message(c, "쿡마나 회차 주소를 확인하세요.");
            return;
        }
        final String key = readKey(c);
        if (key.isEmpty()) {
            message(c, "Firecrawl API 키를 먼저 설정해 주세요.");
            return;
        }
        if (!FirecrawlCore.validKey(key)) {
            message(c, "Firecrawl API 키 형식을 확인하세요.");
            return;
        }
        FirecrawlConsent.State plan = FirecrawlConsent.beforeRequest(consented(c));
        if (plan.askNotice) {
            showConsentDialog(c, agreed -> {
                FirecrawlConsent.State next = FirecrawlConsent.afterRequestNotice(agreed);
                if (!next.allowed) return; // 취소: 외부 전송 없음
                if (next.consent) grantConsent(c);
                startRequest(c, key, url);
            });
            return;
        }
        if (!plan.allowed) return;
        startRequest(c, key, url);
    }

    private static void startRequest(final Context c, final String key, final String url) {
        if (!canShow(c)) return;
        if (!FirecrawlConsent.beforeRequest(consented(c)).allowed) return;

        final Dialog dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        final TextView status = new TextView(c);
        status.setPadding(18, 18, 18, 18);
        status.setText("Firecrawl에서 회차 확인 중 · 이용량이 발생할 수 있습니다.");
        p.addView(status);
        Button close = new Button(c);
        close.setText("닫기");
        p.addView(close);
        final WebView web = new WebView(c);
        p.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(p);

        // 닫힘 가드: 백그라운드 스레드·메인 콜백은 약참조와 open 만 보고 View·Dialog·Context를 붙잡지 않는다.
        final AtomicBoolean open = new AtomicBoolean(true);
        final Handler main = new Handler(Looper.getMainLooper());
        final WeakReference<Dialog> dialogRef = new WeakReference<>(dialog);
        final WeakReference<TextView> statusRef = new WeakReference<>(status);
        final WeakReference<WebView> webRef = new WeakReference<>(web);
        final Runnable[] poll = new Runnable[1];

        close.setOnClickListener(v -> {
            Dialog d = dialogRef.get();
            if (d != null) d.dismiss();
        });
        dialog.setOnDismissListener(v -> {
            open.set(false);
            if (poll[0] != null) {
                web.removeCallbacks(poll[0]);
                poll[0] = null;
            }
            web.stopLoading();
            if (web.getParent() instanceof ViewGroup) {
                ((ViewGroup) web.getParent()).removeView(web);
            }
            web.destroy();
        });
        try {
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) window.setLayout(-1, -1);
        } catch (RuntimeException e) {
            open.set(false);
            web.destroy();
            return;
        }

        Thread worker = new Thread(() -> {
            FirecrawlCore.Reply r = FirecrawlCore.scrape(key, url, FirecrawlCore.HTTPS);
            if (!open.get()) return; // 화면이 닫혔으면 결과를 버린다
            main.post(() -> {
                if (!open.get()) return;
                Dialog d = dialogRef.get();
                TextView s = statusRef.get();
                WebView w = webRef.get();
                if (d == null || !d.isShowing() || s == null || w == null) return;
                if (r.error != FirecrawlCore.Error.NONE) {
                    s.setText(errorText(r.error));
                    return;
                }
                render(w, s, r.images, open, poll);
            });
        }, "firecrawl-request");
        worker.setDaemon(true);
        worker.start();
    }

    private static String errorText(FirecrawlCore.Error e) {
        switch (e) {
            case MISSING_KEY: return "API 키를 먼저 설정해 주세요.";
            case BAD_KEY: return "API 키 형식을 확인하세요.";
            case REJECTED: return "인증 또는 접근 거부(401/403). 키와 서비스 권한을 확인하세요.";
            case LIMIT: return "사용량 한도 또는 요청 제한(402/429). Firecrawl 계정을 확인하세요.";
            case NETWORK: return "네트워크 연결에 실패했습니다.";
            case EMPTY: return "본문 이미지 후보를 찾지 못했습니다.";
            default: return "Firecrawl 응답을 처리하지 못했습니다.";
        }
    }

    private static void message(Context c, String s) {
        if (!canShow(c)) return;
        new AlertDialog.Builder(c).setMessage(s).setPositiveButton("확인", null).show();
    }

    /** Activity가 이미 닫기를 시작했거나 파괴됐으면 다이얼로그를 띄우지 않는다. */
    private static boolean canShow(Context c) {
        if (c == null) return false;
        if (c instanceof Activity) {
            Activity a = (Activity) c;
            return !a.isFinishing() && !a.isDestroyed();
        }
        return true;
    }

    private static void render(final WebView web, final TextView status, List<String> urls,
                               final AtomicBoolean open, final Runnable[] poll) {
        WebSettings s = web.getSettings();
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }
        });
        String arr = new JSONArray(urls).toString()
                .replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026");
        String page = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src https:; script-src 'unsafe-inline'; style-src 'unsafe-inline'\">"
                + "<style>body{background:#111;margin:0}img{width:100%;height:auto;display:none}</style></head><body>"
                + "<script>var total=0,done=0,failed=0;var urls=" + arr + ";"
                + "urls.forEach(function(u){var i=new Image();i.onload=function(){done++;if(i.naturalWidth>=200&&i.naturalHeight>=200){i.style.display='block';total++}};"
                + "i.onerror=function(){done++;failed++};i.src=u;document.body.appendChild(i)});</script></body></html>";
        status.setText("이미지 후보를 불러오는 중입니다. 실제 이미지가 확인되면 표시합니다.");
        web.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null);
        final long start = SystemClock.uptimeMillis();
        poll[0] = () -> {
            if (!open.get() || !web.isAttachedToWindow()) return;
            web.evaluateJavascript("[total,done,failed,urls.length]", value -> {
                if (!open.get()) return;
                try {
                    JSONArray a = new JSONArray(value);
                    int found = a.getInt(0), done = a.getInt(1), all = a.getInt(3);
                    status.setText(found > 0
                            ? "표시된 이미지 " + found + "장 · 확인 " + done + "/" + all
                            : done >= all
                                    ? "표시 가능한 본문 이미지를 찾지 못했습니다."
                                    : "이미지 확인 중 " + done + "/" + all);
                    if (done < all && SystemClock.uptimeMillis() - start < POLL_LIMIT_MS) {
                        if (open.get()) web.postDelayed(poll[0], 1000);
                    } else if (done < all) {
                        status.append(" · 일부 응답 지연");
                    }
                } catch (Exception ignored) {
                    if (open.get()) {
                        status.setText("이미지 표시 상태를 확인하지 못했습니다.");
                    }
                }
            });
        };
        web.postDelayed(poll[0], 1000);
    }
}
