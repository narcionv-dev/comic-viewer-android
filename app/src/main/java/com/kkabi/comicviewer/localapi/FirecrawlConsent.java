package com.kkabi.comicviewer.localapi;

/**
 * P0-3 Firecrawl 외부 전송 사전 고지·동의의 순수 규칙과 문구.
 *
 * Android 런타임(Context·SharedPreferences·Dialog) 없이 단위 테스트할 수 있도록
 * 상태 전이를 순수 함수와 값 객체로 둔다. 실제 저장·다이얼로그·요청은 [FirecrawlUi]가 맡는다.
 *
 * 정책(일관된 재동의 규칙):
 * - 기본값은 꺼짐 + 동의 없음.
 * - 스위치를 ON으로 바꾸려면 동의가 먼저 필요하다(동의 전에는 ON으로 바뀌지 않고 요청도 0건).
 * - 스위치를 OFF로 바꿔도 동의 기록은 유지해, 다시 ON할 때 같은 안내를 반복하지 않는다.
 * - 설정의 「Firecrawl 외부 전송 안내」에서 언제든 고지 문구를 다시 보고 「동의 철회」로 초기화할 수 있다.
 * - API 키를 삭제하면 키가 없어 요청할 수 없으므로 동의도 초기화하고 스위치를 끈다.
 */
final class FirecrawlConsent {

    /** 기존 `FirecrawlUi`의 SharedPreferences 이름을 그대로 쓴다. */
    static final String PREF = "firecrawl_options";
    static final String KEY_ENABLED = "enabled";
    /** P0-3에서 추가한 동의 기록 키(기존 설치본은 값이 없어 false=재동의 필요). */
    static final String KEY_CONSENT = "consent_v1";

    /** 사전 고지 제목. */
    static final String NOTICE_TITLE = "Firecrawl 외부 전송 안내";
    /** 사전 고지 본문 — 외부 서버·URL·경로·쿼리 파라미터 전송과 키 암호화 저장을 함께 밝힌다. */
    static final String NOTICE_MESSAGE =
            "Firecrawl 사용 시 현재 열려는 페이지의 URL·경로·쿼리 파라미터가 외부 서버(api.firecrawl.dev)로 전송됩니다.\n\n"
            + "API 키는 기기 내 암호화 저장(KeyStore AES-GCM)되지만 요청 URL은 외부로 나갑니다. "
            + "Firecrawl 이용량이 발생할 수 있습니다.";
    static final String CONFIRM = "동의하고 사용";
    static final String CANCEL = "취소(사용 안 함)";
    /** 설정에서 고지 문구를 다시 여는 행/버튼 이름. */
    static final String REVIEW_BUTTON = "Firecrawl 외부 전송 안내";
    static final String REVOKE = "동의 철회";
    static final String CLOSE = "닫기";
    static final String CONSENT_ON = "동의함";
    static final String CONSENT_OFF = "동의 안 함";
    static final String CONSENT_STATUS_PREFIX = "동의 상태: ";

    private FirecrawlConsent() {}

    /** 동의·스위치·요청의 다음 상태. */
    static final class State {
        /** 스위치의 유효 ON/OFF. 동의 없이는 항상 false다. */
        final boolean enabled;
        /** 동의 기록. */
        final boolean consent;
        /** 사전 고지 다이얼로그를 먼저 띄워야 하는지. */
        final boolean askNotice;
        /** 실제 Firecrawl 요청을 보내도 되는지. */
        final boolean allowed;

        State(boolean enabled, boolean consent, boolean askNotice, boolean allowed) {
            this.enabled = enabled;
            this.consent = consent;
            this.askNotice = askNotice;
            this.allowed = allowed;
        }
    }

    /** 저장된 ON과 동의가 모두 있어야 실제로 켜진 것으로 본다(동의 전 요청 0건). */
    static boolean effectivelyEnabled(boolean storedEnabled, boolean hasConsent) {
        return storedEnabled && hasConsent;
    }

    static boolean needsNotice(boolean hasConsent) {
        return !hasConsent;
    }

    /**
     * 스위치 전환 요청.
     * - OFF: 동의는 유지하고 끈다.
     * - 동의가 있는 ON: 바로 켠다.
     * - 동의가 없는 ON: 켜지 않고 고지 다이얼로그를 먼저 묻는다.
     */
    static State onToggle(boolean storedEnabled, boolean hasConsent, boolean turningOn) {
        if (!turningOn) {
            return new State(false, hasConsent, false, false);
        }
        if (hasConsent) {
            return new State(true, true, false, false);
        }
        return new State(effectivelyEnabled(storedEnabled, hasConsent), hasConsent, true, false);
    }

    /** 스위치 ON 고지에서 「동의하고 사용」/「취소(사용 안 함)」를 고른 뒤 상태. */
    static State afterToggleNotice(boolean agreed, boolean hadConsent) {
        if (agreed) {
            return new State(true, true, false, false);
        }
        // 취소하면 ON 전환을 중단한다. 기존 동의 기록은 건드리지 않는다.
        return new State(false, hadConsent, false, false);
    }

    /** 실제 Firecrawl 요청 직전. 동의가 없으면 요청하지 않고 고지를 먼저 띄운다. */
    static State beforeRequest(boolean hasConsent) {
        if (hasConsent) {
            return new State(true, true, false, true);
        }
        return new State(false, false, true, false);
    }

    /** 요청 직전 고지에서 고른 결과. 거절이면 요청은 0건이다. */
    static State afterRequestNotice(boolean agreed) {
        if (agreed) {
            return new State(true, true, false, true);
        }
        return new State(false, false, false, false);
    }

    /** 설정에서 「동의 철회」: 동의를 지우고 스위치도 끈다. */
    static State revoke() {
        return new State(false, false, false, false);
    }

    /** API 키 삭제: 키가 없으면 요청할 수 없으므로 동의 초기화 + 스위치 끔. */
    static State afterKeyDeleted() {
        return revoke();
    }
}
