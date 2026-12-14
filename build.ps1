# 构建 ReadFlow Spike（无需安装 Android Studio）
#
#   .\build.ps1                 构建 debug APK
#   .\build.ps1 --info          额外参数透传给 gradle
#
# 工具链全部在 .toolchain 下：jdk-17 / android-sdk / gradle-8.9。
# 依赖缓存在 .gradle-home，首次构建会下载约 170MB。
#
# 实现说明：gradle 通过一个临时 .bat 调用并把输出写进 .tmp\gradle.log。
# 这样在受限终端里也不会因为 stdout 管道权限而失败，构建失败时还能直接看日志末尾。

param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]] $GradleArgs
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$jdk = Join-Path $root ".toolchain\jdk-17"
$sdk = Join-Path $root ".toolchain\android-sdk"
$gradleBat = Join-Path $root ".toolchain\gradle-8.9\bin\gradle.bat"

foreach ($p in @($jdk, $sdk, $gradleBat)) {
    if (-not (Test-Path $p)) { throw "缺少工具链：$p" }
}

$androidUserHome = Join-Path $root ".android-home"
$gradleUserHome = Join-Path $root ".gradle-home"
$tmp = Join-Path $root ".tmp"
$log = Join-Path $tmp "gradle.log"
$runner = Join-Path $tmp "gradle-run.bat"

foreach ($d in @($androidUserHome, $gradleUserHome, $tmp)) {
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

$extra = if ($GradleArgs) { " " + ($GradleArgs -join " ") } else { "" }

$batLines = @(
    '@echo off',
    'setlocal',
    "set `"JAVA_HOME=$jdk`"",
    "set `"ANDROID_HOME=$sdk`"",
    "set `"ANDROID_SDK_ROOT=$sdk`"",
    "set `"ANDROID_USER_HOME=$androidUserHome`"",
    "set `"GRADLE_USER_HOME=$gradleUserHome`"",
    "set `"TMP=$tmp`"",
    "set `"TEMP=$tmp`"",
    'set "PATH=%JAVA_HOME%\bin;%PATH%"',
    "`"$gradleBat`" -p `"$root\spike`" assembleDebug --no-daemon --stacktrace$extra > `"$log`" 2>&1",
    'exit /b %ERRORLEVEL%'
)
Set-Content -LiteralPath $runner -Value ($batLines -join "`r`n") -Encoding ascii

Write-Host "构建中（首次会下载依赖）…" -ForegroundColor Cyan
# 用 Start-Process + 文件重定向，而不是 & 调用：受限沙箱下子进程的 stdout 管道会被拒绝
$outFile = Join-Path $tmp "gradle-out.txt"
$errFile = Join-Path $tmp "gradle-err.txt"
$proc = Start-Process -FilePath "cmd.exe" `
    -ArgumentList "/c", "`"$runner`"" `
    -NoNewWindow -PassThru -Wait `
    -RedirectStandardOutput $outFile -RedirectStandardError $errFile
# cmd 有时拿不到退出码，改为以日志里的 BUILD SUCCESSFUL 为准
$succeeded = (Test-Path $log) -and ((Get-Content -LiteralPath $log -Raw -Encoding utf8) -match "BUILD SUCCESSFUL")

if (-not $succeeded) {
    Write-Host "构建失败，日志末尾：" -ForegroundColor Red
    if (Test-Path $log) { Get-Content -LiteralPath $log -Tail 40 }
    throw "gradle 构建失败"
}

$apk = Join-Path $root "spike\app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apk)) { throw "构建成功但没有找到 APK" }

$size = [math]::Round((Get-Item $apk).Length / 1MB, 1)
Write-Host ""
Write-Host "APK: $apk ($size MB)" -ForegroundColor Green

# 复制一份带版本号的文件到工作区根目录，方便直接拷进平板
$gradleKts = Join-Path $root "spike\app\build.gradle.kts"
$versionName = if (Test-Path $gradleKts) {
    $m = Select-String -Path $gradleKts -Pattern 'versionName\s*=\s*"([^"]+)"'
    if ($m) { $m.Matches[0].Groups[1].Value } else { $null }
} else { $null }
if ($versionName) {
    $named = Join-Path $root "ReadFlow-Spike-v$versionName.apk"
    Copy-Item -LiteralPath $apk -Destination $named -Force
    Write-Host "已复制: $named" -ForegroundColor Green
    $latest = Join-Path $root "ReadFlow-Spike-latest.apk"
    Copy-Item -LiteralPath $apk -Destination $latest -Force
    Write-Host "已复制: $latest" -ForegroundColor Green
}

# 注意：不在这里调用 adb —— 受限沙箱下子进程管道会被拒绝，会误报构建失败。
# 需要装到平板时，用文件管理器打开 APK，或在放开沙箱的环境里手动 adb install -r。
