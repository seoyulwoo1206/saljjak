# 유지보수 및 업데이트 방법

## 프로젝트 구조

```
app/src/main/java/app/saljjak/
├─ App.kt, AppContainer.kt        수동 DI. 암호화 키 → DB → 저장소(Core) 순서로 초기화
├─ MainActivity.kt                 단일 Activity. 화면 보호(FLAG_SECURE·최근 앱 숨김), 내부 인텐트 토큰 검증
├─ capture/                        알림 수집
│  ├─ CaptureService.kt            NotificationListenerService (이벤트 기반, 폴링 없음)
│  ├─ NotificationExtractor.kt     Android Notification → RawNotification (Android 의존 부분)
│  ├─ NotificationParser.kt        RawNotification → 메시지 목록 (순수 코드, 단위 테스트 대상)
│  ├─ CapturePipeline.kt           채널 + 150ms 묶음 처리, 이미지 저장, 키워드·플로팅 연동
│  ├─ ServiceStatus.kt, BootReceiver.kt
├─ data/db/                        Room + SQLCipher (Entities, Daos, AppDatabase/Migrations)
├─ data/repo/                      MessageRepository, MediaRepository(암호화 이미지), RetentionManager
├─ data/settings/                  DataStore(민감하지 않은 설정)
├─ security/                       KeyManager(Keystore), MediaCipher, PinHasher/PinVault, AppLockManager
├─ alert/                          KeywordMatcher(순수), AlertNotifier(알림 채널)
├─ floating/                       오버레이 버튼·미리보기 패널
├─ backup/                         BackupCrypto(순수, 청크 AES-GCM), BackupManager, ExportManager/Formatter
└─ ui/                             Compose 화면 (대화/검색/보관함/설정, 잠금, 채팅, 갤러리)
app/src/test/                      JVM 단위 테스트
app/schemas/                       Room 스키마 기록(마이그레이션 검증용 — 반드시 커밋)
```

## 앱 업데이트 절차

1. `app/build.gradle.kts`의 `versionCode`를 1 올리고 `versionName`을 바꿉니다.
2. `.\gradlew.bat testDebugUnitTest assembleRelease` → `scripts\verify-apk.ps1` 실행.
3. **같은 서명 키(keystore/release.jks)** 로 서명된 APK를 덮어 설치합니다. 기록은 유지됩니다.
   - 서명 키가 다르면 설치가 거부됩니다. 기존 앱을 지우면 기록(암호화 키 포함)이 모두 사라지므로, 그 전에 [설정 › 백업 및 내보내기]에서 암호화 백업을 만드세요.

## DB 스키마 변경(마이그레이션)

1. 엔티티를 수정하고 `AppDatabase`의 `version`을 올립니다.
2. `data/db/AppDatabase.kt`의 `Migrations.ALL`에 `Migration(n, n+1)`을 추가합니다. (`fallbackToDestructiveMigration`은 사용하지 않습니다 — 사용자 기록 보존.)
3. 빌드하면 `app/schemas/…/n+1.json`이 생성됩니다. 이전 버전 JSON과 함께 커밋하세요.
4. 마이그레이션이 없으면 앱이 DB를 열지 못하고 '저장된 기록을 열 수 없습니다' 화면이 뜹니다(데이터는 그대로 남아 있으므로 마이그레이션을 추가한 새 버전을 설치하면 복구됩니다).

## 새 메신저 지원 / 메신저 알림 형식 변경 대응

- 대부분의 메신저는 `MessagingStyle`을 사용하므로 별도 코드 없이 동작합니다.
- 특정 앱이 다른 형식을 쓰면 `NotificationParser`에 패키지별 분기를 추가하고, `NotificationParserTest`에 그 앱의 알림 모양을 재현하는 테스트를 추가합니다.
- 기본 목록은 `util/AppInfoCache.kt`의 `KnownApps`입니다. 목록에 없는 앱도 설정에서 바로 추가할 수 있습니다.
- 카카오톡 업데이트로 기록이 이상해지면: 진단 화면의 '마지막 알림 수신' 시각과 '최근 기록' 수를 비교하고, 파서 테스트에 새 형식을 추가해 수정합니다.

## 의존성 업데이트 시 보안 확인

- 라이브러리를 추가·업데이트한 뒤에는 반드시 `scripts\verify-apk.ps1`을 실행하세요.
- 빌드 단계에서 최종 매니페스트에 `INTERNET` 등 금지 권한이 들어오면 빌드가 실패합니다(`app/build.gradle.kts`의 `forbiddenPermissions`).
- 광고·분석·원격 설정·크래시 리포팅 SDK(Firebase, GMS, Sentry 등)는 추가하지 마세요. 검증 스크립트가 감지합니다.
- 로그: `android.util.Log`를 사용하지 마세요. 릴리스 빌드는 R8 규칙으로 모든 Log 호출을 제거하지만, 원칙적으로 소스에도 두지 않습니다(검증 스크립트가 검사).
