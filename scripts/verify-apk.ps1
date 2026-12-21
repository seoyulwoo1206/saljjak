# Security verification for the built APK (no network permission, exposed components, backup, signature, SDKs).
# Usage:  powershell -ExecutionPolicy Bypass -File scripts\verify-apk.ps1 [-Apk <path>]
param(
    [string]$Apk = "$PSScriptRoot\..\app\build\outputs\apk\release\app-release.apk"
)

$ErrorActionPreference = "Continue"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$bt = Get-ChildItem "$sdk\build-tools" | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
$aapt2 = Join-Path $bt "aapt2.exe"
$java = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\java.exe" } else { "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" }

if (-not (Test-Path $Apk)) { throw "APK not found: $Apk" }
# aapt2 cannot always open paths containing non-ASCII characters, so work on a temp copy.
$work = Join-Path $env:TEMP ("apkverify_" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory $work | Out-Null
$apkCopy = Join-Path $work "app.apk"
Copy-Item $Apk $apkCopy

$fail = 0
function Pass($m) { Write-Host "[PASS] $m" -ForegroundColor Green }
function Fail($m) { Write-Host "[FAIL] $m" -ForegroundColor Red; $script:fail++ }
function Info($m) { Write-Host "[INFO] $m" }

Write-Host "== APK: $Apk"
Write-Host ("== SHA-256: " + (Get-FileHash $Apk -Algorithm SHA256).Hash)

# 1. Permissions
$perms = & $aapt2 dump permissions $apkCopy
$forbidden = @(
    "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE", "android.permission.READ_SMS", "android.permission.READ_CONTACTS",
    "android.permission.QUERY_ALL_PACKAGES", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.BIND_ACCESSIBILITY_SERVICE", "com.google.android.gms.permission.AD_ID"
)
$found = $forbidden | Where-Object { $p = $_; $perms | Where-Object { $_ -match [regex]::Escape("'$p'") } }
if ($found) { Fail "Forbidden permissions present: $($found -join ', ')" } else { Pass "No network / storage / SMS / contacts / accessibility / ad-id permissions" }
Info "Declared permissions:"
$perms | Where-Object { $_ -match "uses-permission" } | ForEach-Object { Info ("   " + ($_ -replace "uses-permission: name=", "")) }

# 2. Manifest: backup + exported components
$xml = (& $aapt2 dump xmltree --file AndroidManifest.xml $apkCopy) -join "`n"
if ($xml -match 'allowBackup\(0x01010280\)=false') { Pass "allowBackup=false" } else { Fail "allowBackup is not false" }
if ($xml -match 'dataExtractionRules') { Pass "dataExtractionRules present (cloud backup + device transfer excluded)" } else { Fail "dataExtractionRules missing" }

$blocks = [regex]::Split($xml, '(?m)^\s*E: (?=(activity|activity-alias|service|receiver|provider) )')
$exported = @()
foreach ($b in $blocks) {
    if ($b -match '^(activity|activity-alias|service|receiver|provider) ' -and $b -match 'exported\(0x01010010\)=true') {
        $name = if ($b -match 'android:name\(0x01010003\)="([^"]+)"') { $Matches[1] } else { "?" }
        $perm = if ($b -match 'android:permission\(0x01010006\)="([^"]+)"') { $Matches[1] } else { "" }
        $exported += [pscustomobject]@{ Name = $name; Permission = $perm }
    }
}
$allowed = @{
    "app.saljjak.MainActivity" = "";                                  # launcher only
    "app.saljjak.capture.CaptureService" = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"  # system-only bind
}
foreach ($e in $exported) {
    if ($allowed.ContainsKey($e.Name) -and $allowed[$e.Name] -eq $e.Permission) { Pass "Exported (expected): $($e.Name) $($e.Permission)" }
    else { Fail "Unexpected exported component: $($e.Name) permission=$($e.Permission)" }
}
if ($xml -match 'android.intent.action.VIEW|android.intent.action.SEND') { Fail "Activity accepts VIEW/SEND intents" } else { Pass "No VIEW/SEND intent filters" }

# 3. Signature
$sig = & $java --enable-native-access=ALL-UNNAMED -jar (Join-Path $bt "lib\apksigner.jar") verify --print-certs $apkCopy 2>$null
if ($LASTEXITCODE -eq 0) { Pass "APK signature valid"; $sig | Where-Object { $_ -match "SHA-256 digest" } | ForEach-Object { Info "   $_" } } else { Fail "Signature verification failed" }

# 4. Bundled SDK scan (dex type descriptors)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($apkCopy)
$dexText = New-Object System.Text.StringBuilder
foreach ($entry in $zip.Entries) {
    if ($entry.Name -like "classes*.dex") {
        $ms = New-Object IO.MemoryStream
        $s = $entry.Open(); $s.CopyTo($ms); $s.Dispose()
        [void]$dexText.Append([Text.Encoding]::ASCII.GetString($ms.ToArray()))
    }
}
$natives = $zip.Entries | Where-Object { $_.FullName -like "lib/*" } | ForEach-Object { $_.FullName }
$zip.Dispose()
$dex = $dexText.ToString()
$sdkMarkers = @{
    "Firebase" = "Lcom/google/firebase/"; "Google Play Services" = "Lcom/google/android/gms/";
    "Crashlytics" = "crashlytics"; "OkHttp" = "Lokhttp3/"; "Retrofit" = "Lretrofit2/"; "Ktor" = "Lio/ktor/";
    "Facebook SDK" = "Lcom/facebook/"; "AdMob/Ads" = "Lcom/google/ads/"; "Sentry" = "Lio/sentry/"; "AppsFlyer" = "Lcom/appsflyer/";
    "Volley" = "Lcom/android/volley/"; "Coil/Glide network" = "Lcom/bumptech/glide/"
}
$hits = $sdkMarkers.GetEnumerator() | Where-Object { $dex.Contains($_.Value) } | ForEach-Object { $_.Key }
if ($hits) { Fail "Network/analytics SDK classes found: $($hits -join ', ')" } else { Pass "No Firebase / GMS / ads / analytics / crash-report / HTTP-client SDK classes in dex" }
Info "Native libraries: $($natives -join ', ')"

# 5. Source: no logging calls
$src = Join-Path $PSScriptRoot "..\app\src\main\java"
if (Test-Path $src) {
    $logs = Get-ChildItem $src -Recurse -Include *.kt, *.java | Select-String -Pattern 'android\.util\.Log|\bLog\.(v|d|i|w|e|wtf)\(|printStackTrace\(|println\('
    if ($logs) { Fail "Logging calls found in source:"; $logs | ForEach-Object { Info "   $_" } } else { Pass "No Log/println/printStackTrace calls in app source (release build also strips Log via R8)" }
}

Remove-Item -Recurse -Force $work
Write-Host ""
if ($fail -eq 0) { Write-Host "ALL CHECKS PASSED" -ForegroundColor Green; exit 0 } else { Write-Host "$fail CHECK(S) FAILED" -ForegroundColor Red; exit 1 }
