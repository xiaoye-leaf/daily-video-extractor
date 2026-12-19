$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$src = Join-Path $root 'app/java/com/leaf/videoextract'
$test = Join-Path $root 'test'
$lib = Join-Path $test 'libs/json.jar'
$out = Join-Path $test 'out'
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force $out | Out-Null
Write-Host '=== compile parsers (plain JVM) ==='
& javac -encoding UTF-8 -cp $lib -d $out (Join-Path $src 'Parsers.java') (Join-Path $src 'VideoMeta.java') (Join-Path $test 'ParsersTest.java')
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
Write-Host '=== run fixtures ==='
& java '-Dfile.encoding=UTF-8' -cp "$out;$lib" com.leaf.videoextract.ParsersTest (Join-Path $test 'fixtures')
if ($LASTEXITCODE -ne 0) { throw 'tests failed' }
