# 보안 검증 보고서

대상: 살짝보기 1.0.0 (`app.saljjak`) · APK SHA-256: `scripts\verify-apk.ps1` 실행 시 출력
서명 인증서 SHA-256: `685cd61872c9bb0856940453921a6b66ccd8cdaf76ab827f7a14a4fbbf834888`

## 1. 네트워크 차단

- 매니페스트에 `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`를 `tools:node="remove"`로 명시 제거 → 전이 의존성이 추가해도 최종 APK에서 빠짐.
- 빌드 단계 검사: 병합된 최종 매니페스트에 네트워크·저장소·SMS·연락처·접근성·QUERY_ALL_PACKAGES 권한이 있으면 **빌드 실패**.
- 검증 결과(최종 APK): 선언 권한은 `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `RECEIVE_BOOT_COMPLETED`, `PACKAGE_USAGE_STATS`, `USE_BIOMETRIC`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`(AndroidX 내부 서명 권한)뿐.
- Android는 INTERNET 권한이 없는 앱의 소켓 생성을 커널 수준(inet 그룹)에서 거부하므로, 코드에 네트워크 호출이 있더라도 통신할 수 없습니다.
- Firebase·Google Play 서비스·광고·분석·원격 설정·크래시 리포팅·HTTP 클라이언트 라이브러리 없음(dex 검사). 회원가입·로그인 없음.
- EmojiCompat 자동 초기화(다운로드 글꼴 제공자와 IPC 가능)를 제거.

## 2. 권한 최소화 (요청 시점)

| 권한 | 용도 | 요청 시점 |
|---|---|---|
| 알림 접근(서비스 바인딩) | 메시지 수집 | 첫 실행 시 사용자가 시스템 설정에서 허용 |
| POST_NOTIFICATIONS | 키워드 알림, 진단 테스트 알림 | 키워드 알림 화면에서 허용 버튼을 누를 때 |
| SYSTEM_ALERT_WINDOW | 플로팅 버튼 | 플로팅 기능을 켤 때 시스템 설정으로 이동 |
| PACKAGE_USAGE_STATS | 플로팅 '특정 앱 사용 중 제외' | 제외 앱을 지정한 경우에만 안내 |
| RECEIVE_BOOT_COMPLETED | 재부팅 후 재연결 요청 | 일반 권한(자동) |
| USE_BIOMETRIC | 지문 잠금 | 일반 권한(자동), 사용자가 켤 때만 사용 |

접근성 서비스·루팅·QUERY_ALL_PACKAGES·저장소 권한을 사용하지 않습니다. 앱 목록은 `<queries>`의 LAUNCHER 인텐트 범위만 조회합니다.

## 3. 저장 데이터 보호

| 데이터 | 보호 |
|---|---|
| 메시지·대화방·키워드·제외 목록 | SQLCipher 4(AES-256) 전체 DB 암호화. WAL 포함 |
| 이미지 | 파일별 AES-256-GCM(파일명을 AAD로 결합), `noBackupFilesDir/media` |
| 데이터 키(64바이트 난수) | Android Keystore AES-256-GCM 마스터 키로 감싸 `noBackupFilesDir/vault.key`에 저장. 마스터 키는 StrongBox 우선, 불가 시 TEE. 기기 밖 추출 불가 |
| PIN | PBKDF2-HMAC-SHA256(120,000회, 16바이트 salt) 결과를 다시 Keystore HMAC 키로 결합 → 저장값을 빼내도 오프라인 대입 불가 |
| 앱 설정(테마 등) | DataStore(민감 정보 없음) |
| 원본 앱 이동 정보, 최근 알림 앱 목록, 중복 판정용 해시 | 메모리에만 보관 |

- 검증: 디버그 빌드에서 `run-as`로 확인한 결과 DB 첫 16바이트가 난수(평문 SQLite 헤더 없음), 저장된 시험 문자열이 앱 데이터 디렉터리 전체에서 검색되지 않음.
- 키 손실(기기 초기화·Keystore 오류) 시 앱은 데이터를 지우지 않고 안내 화면을 표시하며, 사용자가 선택할 때만 초기화합니다.
- 마스터 키에 사용자 인증 조건을 걸지 않은 이유: 화면이 잠긴 상태에서도 메시지를 저장해야 하기 때문입니다(앱 잠금은 화면 접근 제어).

## 4. 유출 경로 차단

- **클라우드 백업·기기 간 이전**: `allowBackup=false`, `fullBackupContent=false`, `dataExtractionRules`에서 모든 도메인 제외.
- **로그**: 소스에 Log/println/printStackTrace 없음. 릴리스 R8 규칙으로 android.util.Log 호출 전부 제거. 오류는 종류(클래스 이름)만 진단 화면 메모리에 기록. 에뮬레이터 앱 프로세스 logcat에서 메시지 문자열 0건.
- **화면**: 최근 앱 미리보기 숨김(기본 켬, 잠금 중 항상 숨김), 스크린샷 방지 옵션(FLAG_SECURE), 잠금 화면이 아래 화면의 표시·터치·접근성 트리를 모두 차단.
- **알림**: 키워드 알림은 잠금화면에서 '새 메시지가 있습니다'만 표시(기본값). 이 앱의 알림은 자신의 수집 대상에서 제외.
- **클립보드**: 복사 시 `IS_SENSITIVE` 표시로 키보드·시스템 클립보드 미리보기 노출 방지.
- **외부 구성 요소**: exported는 런처 Activity(외부 데이터 처리 없음, 내부 토큰이 있는 인텐트만 대화방 이동)와 알림 서비스(`BIND_NOTIFICATION_LISTENER_SERVICE` 보호 — 시스템만 바인딩)뿐. ContentProvider는 AndroidX 초기화용 비노출 1개. ProfileInstallReceiver 제거.
- **내보내기**: 사용자가 SAF로 저장 위치를 고를 때만 생성. 평문임을 화면에 경고. CSV 수식 주입 방지.
- **백업 파일**: 비밀번호 기반 PBKDF2(210,000회) + AES-256-GCM 64KiB 청크, 헤더·청크 순서·마지막 청크를 AAD로 인증 → 변조·잘림·비밀번호 오류 검출. 복원은 전체 검증 후에만 DB 변경.

## 5. 운영체제 보안 제한 준수

- 인증번호 등 OS가 리스너에게 가리는 알림 내용을 우회하지 않음.
- 메신저 알림을 취소하거나 알림 동작(답장·읽음)을 실행하지 않음.
- 기록 대상이 아닌 앱의 알림은 내용 추출 전에 버림(패키지 이름만 메모리 목록에 표시).

## 6. 남은 위험

- 루팅되었거나 잠금 해제 상태에서 악성 코드가 앱 프로세스 메모리에 접근하는 공격은 막을 수 없습니다.
- 사용자가 내보낸 평문 파일과 백업 비밀번호 관리는 사용자 책임입니다.
- Compose 텍스트 입력란에 키보드 '개인화 학습 끄기' 플래그를 지정할 API가 없어, 검색어·메모 입력이 키보드 학습에 남을 수 있습니다(Gboard/삼성 키보드의 시크릿 모드 사용 권장).
