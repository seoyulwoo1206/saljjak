# 살짝보기 — 오프라인 알림 메시지 보관함

휴대폰에 표시되는 메신저 알림을 **기기 안에 암호화하여 기록**하고, 원본 메신저를 열지 않고(읽음 표시 없이) 확인할 수 있는 개인용 안드로이드 앱입니다.
인터넷 권한이 없고, 외부 서버·광고·분석 SDK·로그인이 없습니다.

- 대상: Galaxy S25 FE (Android 15+, One UI) 최적화 — **Android 8.0 이상** 설치 가능(minSdk 26, targetSdk 36)
- 기술: Kotlin · Jetpack Compose(Material 3) · Room + SQLCipher · Coroutines/Flow · DataStore · AndroidX Biometric
- 설치 파일: [Releases](https://github.com/seoyulwoo1206/saljjak/releases)의 `saljjak-1.0.1-release.apk` (64비트·32비트 휴대폰 모두 지원)

## 주요 기능

- 알림 접근 서비스로 메시지 실시간 수집, 앱·대화방·발신자 자동 분류, 단체방 발신자 구분, 이중 중복 방지
- 대화 목록(고정·즐겨찾기·별칭·보관·앱 필터·안 읽음), 채팅형 상세(날짜 구분선·새 메시지 표시·대화방 내 검색)
- 이미지·이모티콘 암호화 저장, 갤러리, 확대 보기
- 통합 검색(내용·발신자·메모, 앱·대화방·기간·사진·북마크 필터, 강조)
- 북마크·메모, 다중 선택 복사·삭제, 발신자·대화방 기록 제외
- 키워드/발신자 알림(소리·진동 조합, 잠금화면 내용 숨김)
- 플로팅 버튼(크기·투명도·가장자리 부착·제외 앱, 잠금 시 내용 숨김)
- PIN·지문 잠금, 자동 잠금, 최근 앱 숨김, 스크린샷 방지
- 비밀번호 암호화 백업/복원, TXT·CSV·JSON 내보내기(대화방·기간 지정)
- 저장 공간 사용량, 자동 삭제(북마크 제외), 진단 화면(권한·연결·배터리·자가 점검)

## 문서

| 문서 | 내용 |
|---|---|
| [docs/BUILD_AND_INSTALL.md](docs/BUILD_AND_INSTALL.md) | 빌드 및 설치 안내 |
| [docs/FEATURES.md](docs/FEATURES.md) | 기능별 구현 현황 |
| [docs/VERIFICATION.md](docs/VERIFICATION.md) | 요구사항 대비 검증 체크리스트(수행/미수행 구분) |
| [docs/SECURITY_REPORT.md](docs/SECURITY_REPORT.md) | 보안 검증 보고서 |
| [docs/LIMITATIONS.md](docs/LIMITATIONS.md) | 알려진 버그 및 기술적 한계 |
| [docs/MAINTENANCE.md](docs/MAINTENANCE.md) | 유지보수 및 업데이트 방법, 프로젝트 구조 |

## 빠른 검증

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat testDebugUnitTest assembleRelease
powershell -ExecutionPolicy Bypass -File scripts\verify-apk.ps1
```

이 앱은 Cachalot의 '메세지 몰래보기'와 같은 원리(알림 접근)를 사용하지만, UI·소스코드는 독자적으로 작성되었습니다.
