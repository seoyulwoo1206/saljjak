# 빌드 및 설치 안내서 — 살짝보기

## 1. 결과물 위치

| 파일 | 설명 |
|---|---|
| `dist/saljjak-1.0.1-release.apk` | 설치용 APK (릴리스 서명, R8 최적화, Android 8.0+, arm64/armeabi-v7a) |
| `keystore/release.jks`, `keystore.properties` | **릴리스 서명 키 — 반드시 따로 백업하세요.** 잃어버리면 같은 앱으로 업데이트 설치를 할 수 없습니다(삭제 후 재설치 = 기록 삭제). git·클라우드에 올리지 마세요(.gitignore 처리됨). |
| `scripts/verify-apk.ps1` | APK 보안 검증 스크립트 |

## 2. 휴대폰(Galaxy S25 FE)에 설치

1. APK 파일을 휴대폰으로 옮깁니다(USB 케이블 복사 권장. 메신저·클라우드로 보내도 되지만 파일 자체에는 개인 데이터가 없습니다).
2. 내 파일 앱에서 APK를 누르고 **출처를 알 수 없는 앱 설치**를 해당 앱에 한해 허용합니다.
   - One UI의 **자동 차단(Auto Blocker)** 이 켜져 있으면 설치가 막힙니다. 설정 › 보안 및 개인정보 보호 › 자동 차단에서 잠시 끄고 설치한 뒤 다시 켜세요.
3. 앱을 열면 **시작하기** 화면이 나옵니다.
   - **설정에서 허용** → 알림 접근 목록에서 '살짝보기'를 켭니다.
   - Android 13 이상에서는 직접 설치한 앱에 **제한된 설정**이 걸려 알림 접근을 켤 수 없을 수 있습니다. 이때는 설정 › 애플리케이션 › 살짝보기 › 오른쪽 위 ⋮ › **제한된 설정 허용** 후 다시 켭니다.
   - 기록할 메신저를 확인하고 **시작**을 누릅니다.
4. 권장: [설정 › 문제 해결 및 진단]에서 **배터리 최적화 예외**와 **수집 동작 점검**을 실행합니다.

### 설치가 안 될 때

| 증상 | 원인·해결 |
|---|---|
| 설치 버튼을 눌러도 바로 막힘, "자동 차단" 안내 | 삼성 **자동 차단(Auto Blocker)**. 설정 › 보안 및 개인정보 보호 › 자동 차단을 잠시 끄고 설치 후 다시 켜기 |
| "이 출처의 앱을 설치할 수 없음" | APK를 연 앱(내 파일·카카오톡·브라우저 등)에 **출처를 알 수 없는 앱 설치** 허용 |
| "Play 프로텍트에서 차단됨" / "안전하지 않은 앱" | 개인이 만든 앱이라 표시되는 경고. **세부정보 › 무시하고 설치** |
| "앱이 설치되지 않았습니다" | 같은 이름의 앱이 다른 서명으로 이미 설치됨 → 기존 앱 삭제 후 설치. 또는 Android 7 이하 기기(미지원) |
| "패키지 파싱 오류" | 다운로드가 덜 됨 → 다시 받기 (메신저로 받으면 용량 제한으로 깨질 수 있음) |

USB 디버깅을 쓰는 경우:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r dist\saljjak-1.0.1-release.apk
```

## 3. 소스에서 직접 빌드

필요한 것: Android Studio(번들 JDK 사용), Android SDK Platform 37.1, 인터넷(최초 의존성 다운로드 시에만 — 빌드 PC 기준이며 앱과 무관).

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat testDebugUnitTest assembleRelease
```

- 결과: `app\build\outputs\apk\release\app-release.apk`
- `keystore.properties`가 없으면 릴리스 APK는 서명되지 않습니다. 새로 만들려면:

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -keystore keystore\release.jks -storetype PKCS12 -alias saljjak -keyalg RSA -keysize 4096 -validity 36500
```

  그리고 `keystore.properties`에 `storeFile=keystore/release.jks`, `storePassword=…`, `keyAlias=saljjak`, `keyPassword=…`를 적습니다.
- Android Studio에서 열 때는 프로젝트 폴더를 그대로 엽니다. 경로에 한글이 있어 `android.overridePathCheck=true`가 설정되어 있습니다(빌드는 정상 확인됨).
- 회사·학교망 등에서 `TLS protocol` 오류로 의존성 다운로드가 실패하면 같은 명령을 다시 실행하면 이어서 받습니다(`--max-workers=1` 권장).

## 4. 직접 검증하기

```powershell
powershell -ExecutionPolicy Bypass -File scripts\verify-apk.ps1
```

인터넷 권한 부재, 외부 노출 구성 요소, 백업 차단, 서명, 광고·분석·네트워크 SDK 포함 여부, 소스의 로그 출력 여부를 검사합니다.
또한 빌드 과정 자체에 **병합된 최종 매니페스트에 네트워크 권한이 있으면 빌드가 실패**하도록 검사가 들어 있습니다(`app/build.gradle.kts`).
