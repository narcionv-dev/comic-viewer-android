# 현재 작업 지시서 (CURRENT_TASK)

새 기능·수정은 **ChatGPT(기획/지시) → Muse(디자인) → 까비(`core/`)·까바(`ui/`) 구현 → QA → GitHub 저장 → 테스트 → 최종 검수** 순서로 이 문서를 기준으로 전달하고 결과를 기록합니다.

---

## Task
- (대기 중 — 다음 작업 요청 시 작성)

## Goal
- (이 작업으로 달성하려는 사용자 목표)

## Requirements
- (구체적 요구사항 1)
- (구체적 요구사항 2)

## Do Not
- 기존 읽기 모드·보관함·소설·브라우저 기능 삭제 및 동작 변경 금지
- `core/`와 `ui/`의 책임을 섞는 변경 금지
- 확인되지 않은 사이트 DOM 셀렉터·API 경로 하드코딩 금지
- APK·`local.properties`·keystore·시크릿(서명 번들·PAT) 커밋 금지
- 권한·개인정보 확대, 요청 범위 밖 대규모 리팩터링 금지

## Files to modify
- `예: app/src/main/java/com/kkabi/comicviewer/core/...`
- `예: app/src/main/java/com/kkabi/comicviewer/ui/...`
- `AI/CHANGELOG.md`

## Acceptance Criteria
- [ ] `gradle testDebugUnitTest` 통과 (코어·ui 단위 테스트)
- [ ] `gradle assembleDebug` 성공, CI `Build APK` 초록
- [ ] `core/` 동작이 ui 변경과 무관하게 유지됨
- [ ] RAM 누수 점검(WebView·코루틴·리스너 정리) 결과 기록
- [ ] 실기기에서 기존 읽기·보관함·소설 흐름 회귀 없음

## Test Result
- (구현 후 실제 실행한 명령과 결과, CI 실행 번호, 실기기 확인 내용을 기록)

## Final Result
- (최종 커밋 해시, 병합 PR 번호, 전달한 APK 이름, 남은 주의사항 기록)

---

## 마지막 완료 작업 (2026-12-11)

- **Task**: 보관함 비우기 · 최근 기록 비우기 + 회차 묶음 저장의 남은 화·이미지 진행 표기
- **커밋**: 코어 `e356f92` → ui `e943f32` → 병합 `86dd165` (PR #17)
- **변경 파일**: `core/FavoritesStore.kt`·`core/ReaderPositionStore.kt` 계열, `ui/viewer/BatchSaveModel.kt`·`ui/viewer/ReaderScreen.kt`, 관련 테스트
- **Test Result**: 단위 테스트(`BatchSaveModelTest`·`NovelBatchModelTest` 등) 갱신·통과, CI `Build APK`는 Actions 기록 참조
- **남은 것**: 병합된 APK의 실기기 사용감(묶음 저장 진행 표기·비우기 동작)에 대한 사용자 피드백 대기
