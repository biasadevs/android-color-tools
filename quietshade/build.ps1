param(
    [Parameter(Mandatory=$true)][string]$PlatformDirectory,
    [Parameter(Mandatory=$true)][string]$BuildToolsDirectory,
    [string]$BuildDirectory = (Join-Path $PSScriptRoot 'build')
)
$ErrorActionPreference = 'Stop'
$project = $PSScriptRoot
$platform = (Resolve-Path -LiteralPath $PlatformDirectory).Path
$tools = (Resolve-Path -LiteralPath $BuildToolsDirectory).Path
$androidJar = Join-Path $platform 'android.jar'
$build = [IO.Path]::GetFullPath($BuildDirectory)
New-Item -ItemType Directory -Force -Path $build, (Join-Path $build 'classes'), (Join-Path $build 'dex') | Out-Null
# Gradle owns the application ID; standalone aapt2 needs it in its input manifest.
$manifest = [xml](Get-Content -Raw -LiteralPath (Join-Path $project 'app\src\main\AndroidManifest.xml'))
$manifest.DocumentElement.SetAttribute('package', 'android.app.stubs')
$standaloneManifest = Join-Path $build 'AndroidManifest.xml'
$manifest.Save($standaloneManifest)
function Check-Exit([string]$step) { if ($LASTEXITCODE -ne 0) { throw "$step failed with exit code $LASTEXITCODE" } }
& (Join-Path $tools 'aapt2.exe') compile --dir (Join-Path $project 'app\src\main\res') -o (Join-Path $build 'resources.zip')
Check-Exit 'Resource compilation'
& (Join-Path $tools 'aapt2.exe') link -o (Join-Path $build 'unsigned.apk') -I $androidJar --manifest $standaloneManifest --min-sdk-version 29 --target-sdk-version 36 (Join-Path $build 'resources.zip')
Check-Exit 'Resource linking'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $project 'app\src\main\java') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& javac -encoding UTF-8 --release 8 -classpath $androidJar -d (Join-Path $build 'classes') @sources
Check-Exit 'Java compilation'
& jar cf (Join-Path $build 'classes.jar') -C (Join-Path $build 'classes') .
Check-Exit 'Class archive'
& (Join-Path $tools 'd8.bat') --release --lib $androidJar --min-api 29 --output (Join-Path $build 'dex') (Join-Path $build 'classes.jar')
Check-Exit 'DEX compilation'
& jar uf (Join-Path $build 'unsigned.apk') -C (Join-Path $build 'dex') classes.dex
Check-Exit 'DEX packaging'
& (Join-Path $tools 'zipalign.exe') -f -p 4 (Join-Path $build 'unsigned.apk') (Join-Path $build 'aligned.apk')
Check-Exit 'APK alignment'
$key = Join-Path $build 'prototype.keystore'
if (-not (Test-Path -LiteralPath $key)) {
    & keytool -genkeypair -keystore $key -storepass android -keypass android -alias prototype -dname 'CN=Quiet Shade Prototype' -keyalg RSA -keysize 2048 -validity 3650
    Check-Exit 'Prototype signing key'
}
$apk = Join-Path $project 'QuietShade-0.5.apk'
& (Join-Path $tools 'apksigner.bat') sign --ks $key --ks-pass pass:android --key-pass pass:android --ks-key-alias prototype --out $apk (Join-Path $build 'aligned.apk')
Check-Exit 'APK signing'
& (Join-Path $tools 'apksigner.bat') verify --verbose $apk
Check-Exit 'Signature verification'
Write-Output "Built: $apk"
