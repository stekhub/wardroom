# Builds the Windows app from the jar in target/ (spec 026): an MSI with its own Java runtime,
# or with -Type app-image only the folder that the MSI would install.
#
# Run it from the repository root, after "mvnw.cmd verify" or "mvnw.cmd package":
#
#   .\windows\build-installer.ps1                  the MSI, in target\windows-installer
#   .\windows\build-installer.ps1 -Type app-image  the program folder, to try the launcher
#
# It needs the jpackage of JDK 25 (JAVA_HOME). The MSI also needs the WiX Toolset, version 3 or
# later, on the PATH; the app image does not.
param(
    [ValidateSet('msi', 'app-image')]
    [string]$Type = 'msi'
)

$ErrorActionPreference = 'Stop'

$repository = Split-Path -Parent $PSScriptRoot
$target = Join-Path $repository 'target'
$destination = Join-Path $target 'windows-installer'
$staging = Join-Path $target 'windows-installer-input'

$projectVersion = ([xml](Get-Content (Join-Path $repository 'pom.xml') -Raw)).project.version
$jar = Get-Item (Join-Path $target "wardroom-$projectVersion.jar") -ErrorAction SilentlyContinue
if (-not $jar) {
    throw "There is no wardroom-$projectVersion.jar in $target. Build it first with mvnw.cmd package."
}

# Windows Installer knows only numbers in a version, so 1.1.0-SNAPSHOT is built as 1.1.0.
if ($projectVersion -notmatch '^(\d+\.\d+\.\d+)') {
    throw "The version $projectVersion in pom.xml does not start with three numbers."
}
$version = $Matches[1]

$jpackage = 'jpackage'
if ($env:JAVA_HOME) {
    $jpackage = Join-Path $env:JAVA_HOME 'bin\jpackage.exe'
}

# jpackage copies everything in the input folder, so the jar gets a folder of its own.
Remove-Item -Recurse -Force $staging, $destination -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $staging | Out-Null
Copy-Item $jar.FullName $staging

# The switch of the desktop mode (ADR 0036) and the memory options of the image (JAVA_OPTS in the
# Dockerfile, which explains them). -Xms32m is for Windows only: on a computer with much memory,
# Java would otherwise take the whole heap at the start. The jar loads native code for SQLite and
# for Windows.
$javaOptions = @(
    '-Dwardroom.windows-app=true',
    '-Xms32m',
    '-Xmx160m',
    '-XX:+UseSerialGC',
    '-XX:MinHeapFreeRatio=10',
    '-XX:MaxHeapFreeRatio=30',
    '-XX:TieredStopAtLevel=1',
    '--enable-native-access=ALL-UNNAMED'
)

$arguments = @(
    '--type', $Type,
    '--name', 'Wardroom',
    '--app-version', $version,
    '--vendor', 'stekhub',
    # Windows shows the description as the name of the process, so it is the name.
    '--description', 'Wardroom',
    '--copyright', 'Free software under the GNU Affero General Public License',
    '--input', $staging,
    '--main-jar', $jar.Name,
    '--icon', (Join-Path $PSScriptRoot 'installer\Wardroom.ico'),
    '--dest', $destination
)
foreach ($option in $javaOptions) {
    $arguments += @('--java-options', $option)
}
if ($Type -eq 'msi') {
    # The installer definition takes the pictures of its pages from this folder.
    $env:WARDROOM_INSTALLER_FOLDER = Join-Path $PSScriptRoot 'installer'
    $arguments += @(
        # Shows what the installer toolset says; without it, a failure has no reason.
        '--verbose',
        '--resource-dir', (Join-Path $PSScriptRoot 'installer'),
        '--about-url', 'https://github.com/stekhub/wardroom',
        # For the current user, without an administrator prompt, below %LOCALAPPDATA%.
        '--win-per-user-install',
        '--install-dir', 'Programs\Wardroom',
        # Never change this ID: by it, a new version finds and replaces the installed one.
        '--win-upgrade-uuid', 'b486453d-e948-4bcd-9afa-a17da85c3f43',
        '--win-menu',
        '--win-menu-group', 'Wardroom',
        '--win-shortcut',
        '--win-dir-chooser',
        '--win-shortcut-prompt'
    )
}

& $jpackage @arguments
if ($LASTEXITCODE -ne 0) {
    throw "jpackage ended with code $LASTEXITCODE."
}
Get-ChildItem $destination | ForEach-Object { "Built $($_.FullName)" }
