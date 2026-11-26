param(
    [string]$SdkRoot = $env:ANDROID_HOME,
    [string]$JdkRoot,
    [string]$AndroidJar,
    [string]$BuildTools,
    [string]$Output
)
$ErrorActionPreference = 'Stop'
function Invoke-Checked {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed with exit code $LASTEXITCODE" }
}
if (-not $SdkRoot) { $SdkRoot = $env:ANDROID_SDK_ROOT }
if (-not $SdkRoot) { $SdkRoot = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
if (-not $AndroidJar) { $AndroidJar = Join-Path $SdkRoot 'platforms/android-35/android.jar' }
if (-not $BuildTools) {
    $BuildTools = Join-Path $SdkRoot 'build-tools/35.0.0'
}
if (-not (Test-Path -LiteralPath $AndroidJar -PathType Leaf)) { throw "Android API 35 platform jar missing: $AndroidJar" }
if (-not (Test-Path -LiteralPath (Join-Path $BuildTools 'aapt2.exe') -PathType Leaf)) { throw "Android Build Tools missing: $BuildTools" }
if (-not $JdkRoot) { $JdkRoot = Split-Path -Parent (Split-Path -Parent (Get-Command javac.exe).Source) }
$jdkBin = Join-Path $JdkRoot 'bin'
$javaExe = Join-Path $jdkBin 'java.exe'
$signer = Join-Path $BuildTools 'lib/apksigner.jar'

$source = Join-Path $PSScriptRoot 'app/src/main'
$manifestPath = Join-Path $source 'AndroidManifest.xml'
if (-not $Output) {
    [xml]$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8
    $versionName = $manifest.DocumentElement.GetAttribute('versionName', 'http://schemas.android.com/apk/res/android')
    if ([string]::IsNullOrWhiteSpace($versionName) -or $versionName.IndexOfAny([IO.Path]::GetInvalidFileNameChars()) -ge 0) {
        throw "AndroidManifest.xml needs a versionName that can be used in an APK filename."
    }
    $Output = Join-Path $PSScriptRoot "ShiKe-$versionName.apk"
}

$work = Join-Path $PSScriptRoot '.build'
New-Item -ItemType Directory -Path $work -Force | Out-Null
$stage = Join-Path $work ([Guid]::NewGuid().ToString('N'))
$classes = Join-Path $stage 'classes'
$dex = Join-Path $stage 'dex'
New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
$resources = Join-Path $stage 'resources.zip'
$unsigned = Join-Path $stage 'unsigned.apk'
$aligned = Join-Path $stage 'aligned.apk'

Invoke-Checked (Join-Path $BuildTools 'aapt2.exe') @('compile','--dir',(Join-Path $source 'res'),'-o',$resources)
Invoke-Checked (Join-Path $BuildTools 'aapt2.exe') @('link','-o',$unsigned,'-I',$AndroidJar,'--manifest',
    $manifestPath,'-A',(Join-Path $source 'assets'),$resources)
$java = @(Get-ChildItem -Path (Join-Path $source 'java') -Filter '*.java' -Recurse | ForEach-Object FullName)
Invoke-Checked (Join-Path $jdkBin 'javac.exe') (@('-encoding','UTF-8','--release','8','-classpath',$AndroidJar,'-d',$classes) + $java)
$classFiles = @(Get-ChildItem -Path $classes -Filter '*.class' -Recurse | ForEach-Object FullName)
Invoke-Checked $javaExe (@('-cp',(Join-Path $BuildTools 'lib/d8.jar'),'com.android.tools.r8.D8',
    '--min-api','26','--lib',$AndroidJar,'--output',$dex) + $classFiles)
Invoke-Checked (Join-Path $jdkBin 'jar.exe') @('uf',$unsigned,'-C',$dex,'classes.dex')
Invoke-Checked (Join-Path $BuildTools 'zipalign.exe') @('-f','4',$unsigned,$aligned)

$keystore = Join-Path $work 'shike-dev.jks'
if (-not (Test-Path -LiteralPath $keystore)) {
    Invoke-Checked (Join-Path $jdkBin 'keytool.exe') @('-genkeypair','-noprompt','-keystore',$keystore,'-storetype','PKCS12',
        '-storepass','android','-alias','shike','-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=ShiKe Development')
}
Invoke-Checked $javaExe @('-jar',$signer,'sign','--ks',$keystore,'--ks-key-alias','shike',
    '--ks-pass','pass:android','--v4-signing-enabled','false','--out',$Output,$aligned)
Invoke-Checked $javaExe @('-jar',$signer,'verify','--verbose',$Output)
Write-Output $Output
