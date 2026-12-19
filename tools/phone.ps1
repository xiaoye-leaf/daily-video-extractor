param(
    [string]$Pair = '',
    [string]$Code = '',
    [string]$Connect = '',
    [string]$Apk = '',
    [string]$Shot = '',
    [int]$LogcatSeconds = 0
)
$ErrorActionPreference = 'Continue'
$adb = 'C:\Android\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { throw 'adb missing' }
& $adb start-server 2>&1 | Out-Null

if ($Pair -and $Code) {
    Write-Host "=== pair $Pair ==="
    & $adb pair $Pair $Code
}

if (-not $Connect) {
    Write-Host '=== mdns services（连接端口会列在这里） ==='
    & $adb mdns services
} else {
    Write-Host "=== connect $Connect ==="
    & $adb connect $Connect
}

Write-Host '=== devices ==='
& $adb devices -l

if ($Apk) {
    Write-Host "=== install $Apk ==="
    & $adb install -r $Apk
}

if ($Shot) {
    Write-Host "=== screenshot -> $Shot ==="
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $adb
    $psi.Arguments = 'exec-out screencap -p'
    $psi.RedirectStandardOutput = $true
    $psi.UseShellExecute = $false
    $proc = [System.Diagnostics.Process]::Start($psi)
    $stream = New-Object System.IO.MemoryStream
    $proc.StandardOutput.BaseStream.CopyTo($stream)
    $proc.WaitForExit()
    [System.IO.File]::WriteAllBytes($Shot, $stream.ToArray())
    Write-Host ('bytes: ' + (Get-Item $Shot).Length)
}

if ($LogcatSeconds -gt 0) {
    Write-Host "=== logcat ${LogcatSeconds}s ==="
    & $adb logcat -c
    Start-Sleep -Seconds $LogcatSeconds
    & $adb logcat -d -v brief | Select-String -Pattern 'videoextract|AndroidRuntime|DouyinShare|PageBridge|Capture|Kuaishou' | Select-Object -Last 60
}