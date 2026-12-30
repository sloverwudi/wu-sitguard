# 坐姿监控（SitGuard）一键构建脚本（Windows / PowerShell 7）
# 需要：JDK 17、Android SDK（platform 34）、Gradle 8.7
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

if (-not $env:JAVA_HOME)     { $env:JAVA_HOME = 'C:\wt\jdk-17.0.2' }
if (-not $env:ANDROID_HOME)  { $env:ANDROID_HOME = 'C:\wt\android-sdk' }
$gradle = if ($env:GRADLE_BIN) { $env:GRADLE_BIN }
          elseif (Test-Path 'C:\wt\gradle-8.7\bin\gradle.bat') { 'C:\wt\gradle-8.7\bin\gradle.bat' }
          else { 'gradle' }

$model = Join-Path $root 'app\src\main\assets\pose_landmarker_full.task'
if (-not (Test-Path $model)) {
    Write-Host 'Downloading MediaPipe pose model (pose_landmarker_full.task) ...'
    New-Item -ItemType Directory -Force -Path (Split-Path $model) | Out-Null
    Invoke-WebRequest -Uri 'https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/latest/pose_landmarker_full.task' -OutFile $model
}

$sdk = $env:ANDROID_HOME -replace '\\', '/'
Set-Content -Path (Join-Path $root 'local.properties') -Value "sdk.dir=$sdk" -Encoding ASCII

& $gradle assembleRelease --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed ($LASTEXITCODE)" }

$apk = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$out = Join-Path $dist 'SitGuard-v1.0.apk'
Copy-Item $apk $out -Force
Write-Host "APK: $out"
