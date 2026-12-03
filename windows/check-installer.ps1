# Checks a built MSI (spec 026): installs it for the current user, starts Wardroom once in the
# background on a data folder of its own, waits until it answers, and uninstalls it again.
#
# It is made for the Windows machine of the build. On your own computer it installs and removes
# Wardroom for real, and it removes the entry of "Start with Windows"; your data folder in
# %LOCALAPPDATA%\Wardroom is not touched.
#
#   .\windows\check-installer.ps1 -Msi target\windows-installer\Wardroom-1.1.0.msi
param(
    [Parameter(Mandatory = $true)]
    [string]$Msi
)

$ErrorActionPreference = 'Stop'

$Msi = (Resolve-Path $Msi).Path
$work = Join-Path ([IO.Path]::GetTempPath()) ("wardroom-check-" + [Guid]::NewGuid().ToString('N'))
$dataFolder = Join-Path $work 'data'
$installFolder = Join-Path $env:LOCALAPPDATA 'Programs\Wardroom'
$launcher = Join-Path $installFolder 'Wardroom.exe'
$startMenu = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs'
$runKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
New-Item -ItemType Directory -Force $work | Out-Null

function Invoke-Installer([string[]]$Arguments, [string]$What) {
    $process = Start-Process msiexec.exe -ArgumentList $Arguments -Wait -PassThru
    if ($process.ExitCode -ne 0) {
        Get-Content (Join-Path $work "$What.log") -Tail 60 -ErrorAction SilentlyContinue
        throw "$What ended with code $($process.ExitCode)."
    }
}

function Assert-That([bool]$Condition, [string]$Message) {
    if (-not $Condition) {
        throw $Message
    }
    "ok: $Message"
}

try {
    Invoke-Installer @('/i', "`"$Msi`"", '/qn', '/norestart', '/l*v', "`"$work\install.log`"") 'install'
    Assert-That (Test-Path $launcher) "the program is in $installFolder"
    $shortcut = Get-ChildItem $startMenu -Recurse -Filter 'Wardroom.lnk' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    Assert-That ($null -ne $shortcut) 'the Start menu has an entry'

    Start-Process $launcher -ArgumentList '--background', "--wardroom.data-dir=$dataFolder"
    $status = 'no answer'
    foreach ($attempt in 1..90) {
        Start-Sleep -Seconds 1
        $portFile = Join-Path $dataFolder 'desktop.port'
        if (-not (Test-Path $portFile)) {
            continue
        }
        $match = Select-String -Path $portFile -Pattern '^port=(\d+)$'
        if (-not $match) {
            continue
        }
        $port = $match.Matches[0].Groups[1].Value
        try {
            $answer = Invoke-RestMethod "http://127.0.0.1:$port/windows-app/start-status" -TimeoutSec 2
            $status = "$($answer.application) $($answer.status)"
        } catch {
            $status = 'starting'
        }
        if ($status -eq 'Wardroom RUNNING') {
            break
        }
    }
    Assert-That ($status -eq 'Wardroom RUNNING') "the installed Wardroom answers as running ($status)"
    Assert-That (Test-Path (Join-Path $dataFolder 'credentials.dpapi')) 'the key is protected by Windows'

    # Uninstalling has to remove the entry that "Start with Windows" writes.
    Set-ItemProperty -Path $runKey -Name 'Wardroom' -Value "`"$launcher`" --background"
    Get-Process -Name 'Wardroom' -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep -Seconds 2

    Invoke-Installer @('/x', "`"$Msi`"", '/qn', '/norestart', '/l*v', "`"$work\uninstall.log`"") 'uninstall'
    Assert-That (-not (Test-Path $launcher)) 'uninstalling removed the program'
    $entry = Get-ItemProperty -Path $runKey -Name 'Wardroom' -ErrorAction SilentlyContinue
    Assert-That ($null -eq $entry) 'uninstalling removed the entry of "Start with Windows"'
    Assert-That (Test-Path (Join-Path $dataFolder 'wardroom.db')) 'uninstalling kept the data folder'
} catch {
    Get-Content (Join-Path $dataFolder 'logs\wardroom.log') -Tail 80 -ErrorAction SilentlyContinue
    throw
} finally {
    Get-Process -Name 'Wardroom' -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}
'The installer passed the check.'
