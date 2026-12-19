param([Parameter(Mandatory=$true)][int]$Code, [Parameter(Mandatory=$true)][string]$Name)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$manifest = Join-Path $root '..\android\app\AndroidManifest.xml'
$build = Join-Path $root '..\android\build.ps1'

$m = Get-Content $manifest -Raw -Encoding UTF8
$m = [regex]::Replace($m, 'android:versionCode="\d+"', ('android:versionCode="{0}"' -f $Code))
$m = [regex]::Replace($m, 'android:versionName="[^"]+"', ('android:versionName="{0}"' -f $Name))
Set-Content -Path $manifest -Value $m -Encoding UTF8 -NoNewline

$b = Get-Content $build -Raw -Encoding UTF8
$b = [regex]::Replace($b, '--version-code \d+ --version-name [\d.]+', ('--version-code {0} --version-name {1}' -f $Code, $Name))
$b = [regex]::Replace($b, "video-extractor-[\d.]+\.apk'", ("video-extractor-{0}.apk'" -f $Name))
Set-Content -Path $build -Value $b -Encoding UTF8 -NoNewline

"version -> $Name ($Code)"