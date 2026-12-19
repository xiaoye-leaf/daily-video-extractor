
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk = 'C:\Android\sdk'
$bt = Join-Path $sdk 'build-tools\34.0.0'
$androidJar = Join-Path $sdk 'platforms\android-34\android.jar'
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
$jar = Join-Path $env:JAVA_HOME 'bin\jar.exe'
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'

foreach ($need in @($androidJar, (Join-Path $bt 'aapt2.exe'), (Join-Path $bt 'd8.bat'), (Join-Path $bt 'zipalign.exe'), (Join-Path $bt 'apksigner.bat'))) {
    if (-not (Test-Path $need)) { throw "missing tool: $need" }
}

# aapt2 / d8 dislike non-ASCII working paths, so build inside C:\Android\work
$work = 'C:\Android\work'
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Force $work | Out-Null
Copy-Item (Join-Path $root 'app') (Join-Path $work 'app') -Recurse
Copy-Item (Join-Path $root 'pack_dex.py') (Join-Path $work 'pack_dex.py')
$appDir = Join-Path $work 'app'

$build = Join-Path $work 'build'
$gen = Join-Path $build 'gen'
$classes = Join-Path $build 'classes'
$dexDir = Join-Path $build 'dex'
foreach ($dir in @($build, $gen, $classes, $dexDir)) {
    New-Item -ItemType Directory -Force $dir | Out-Null
}

Write-Host '=== 1/7 aapt2 compile ==='
$resZip = Join-Path $build 'res.zip'
& (Join-Path $bt 'aapt2.exe') compile --dir (Join-Path $appDir 'res') -o $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '=== 2/7 aapt2 link ==='
$unsigned = Join-Path $build 'app-unsigned.apk'
& (Join-Path $bt 'aapt2.exe') link -o $unsigned -I $androidJar --manifest (Join-Path $appDir 'AndroidManifest.xml') --java $gen --min-sdk-version 24 --target-sdk-version 34 --version-code 37 --version-name 3.2.0 $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '=== 3/7 javac ==='
$sources = @()
$sources += Get-ChildItem -Path (Join-Path $appDir 'java') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources += Get-ChildItem -Path $gen -Recurse -Filter *.java | ForEach-Object { $_.FullName }
Write-Host "sources: $($sources.Count)"
& $javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $androidJar -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '=== 4/7 d8 ==='
# 类文件很多时命令行会超长，先打成 jar 再交给 d8
$classesJar = Join-Path $build 'classes.jar'
& $jar cf $classesJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
& (Join-Path $bt 'd8.bat') --lib $androidJar --min-api 24 --output $dexDir $classesJar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '=== 5/7 add classes.dex ==='
& python (Join-Path $work 'pack_dex.py') $unsigned (Join-Path $dexDir 'classes.dex')
if ($LASTEXITCODE -ne 0) { throw 'pack_dex failed' }

Write-Host '=== 6/7 zipalign ==='
$aligned = Join-Path $build 'app-aligned.apk'
& (Join-Path $bt 'zipalign.exe') -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '=== 7/7 sign ==='
$ks = 'C:\Android\debug.keystore'
if (-not (Test-Path $ks)) {
    Write-Host 'creating debug keystore'
    & $keytool -genkeypair -v -keystore $ks -storetype JKS -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Video Extractor,O=Leaf,C=CN" | Out-Null
}
$dist = Join-Path $root '..\dist_android'
if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Force $dist | Out-Null }
$out = Join-Path $dist 'video-extractor-3.2.0.apk'
if (Test-Path $out) { Remove-Item $out -Force }
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --v1-signing-enabled true --v2-signing-enabled true --out $out $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
& (Join-Path $bt 'apksigner.bat') verify --print-certs $out
Write-Host ''
Write-Host '=== done ==='
Get-Item $out | Select-Object FullName, Length, LastWriteTime | Format-List
& (Join-Path $bt 'aapt2.exe') dump badging $out | Select-Object -First 5
