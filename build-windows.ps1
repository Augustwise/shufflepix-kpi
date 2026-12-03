<#
.SYNOPSIS
Builds the standalone Windows x64 edition of ShufflePix using JDK 21.
.EXAMPLE
.\build-windows.ps1 -JdkHome 'C:\Path\To\jdk-21'
.EXAMPLE
.\build-windows.ps1 -Installer
Requires WiX Toolset 3 on PATH and also produces an installer EXE.
#>
[CmdletBinding()]
param(
    [string] $JdkHome = $env:JAVA_HOME,
    [switch] $Installer
)

$ErrorActionPreference = 'Stop'

if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'Build the Windows package on Windows.'
}

if ($JdkHome) {
    $jpackage = Join-Path $JdkHome 'bin/jpackage.exe'
    if (-not (Test-Path -LiteralPath $jpackage -PathType Leaf)) {
        throw 'Set JAVA_HOME or -JdkHome to a Windows x64 JDK 21 with jpackage.'
    }
    $jpackage = (Get-Item -LiteralPath $jpackage).FullName
} else {
    $jpackage = (Get-Command jpackage.exe -CommandType Application -ErrorAction SilentlyContinue).Source
    if (-not $jpackage) {
        throw 'Set JAVA_HOME or -JdkHome to a Windows x64 JDK 21 with jpackage.'
    }
}

$JdkHome = Split-Path -Parent (Split-Path -Parent $jpackage)
$jdkVersion = & $jpackage --version
$jdkRelease = Get-Content -LiteralPath (Join-Path $JdkHome 'release')
if ($LASTEXITCODE -ne 0 -or $jdkVersion -notmatch '^21(?:\.|$)' -or
    -not ($jdkRelease -match '^OS_ARCH="(?:x86_64|amd64)"$')) {
    throw "A Windows x64 JDK 21 is required. Check '$JdkHome'."
}

if ($Installer -and (-not (Get-Command candle.exe -ErrorAction SilentlyContinue) -or
                     -not (Get-Command light.exe -ErrorAction SilentlyContinue))) {
    throw 'Add WiX Toolset 3 (candle.exe and light.exe) to PATH to build the installer.'
}

$tar = (Get-Command tar.exe -CommandType Application).Source
[xml] $pom = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'pom.xml') -Raw
$appVersion = $pom.project.version -replace '-SNAPSHOT$', ''
$target = Join-Path $PSScriptRoot 'shufflepix-desktop/target'
$inputDirectory = Join-Path $target 'jpackage-input'
$windowsDirectory = Join-Path $target 'windows'
$appImage = Join-Path $windowsDirectory 'ShufflePix'
$previousJavaHome = $env:JAVA_HOME

Push-Location $PSScriptRoot
try {
    $env:JAVA_HOME = $JdkHome
    & .\mvnw.cmd -Pwindows-desktop clean package
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }

    Copy-Item -LiteralPath (Join-Path $target 'shufflepix-desktop.jar') -Destination $inputDirectory
    $postgresDirectory = Join-Path $inputDirectory 'postgresql'
    New-Item -Path $postgresDirectory -ItemType Directory | Out-Null
    & $tar -xf (Join-Path $target 'postgres-windows-x86_64.txz') -C $postgresDirectory
    if ($LASTEXITCODE -ne 0) { throw 'Extracting the PostgreSQL archive failed.' }
    Copy-Item -Path (Join-Path $PSScriptRoot 'shufflepix-desktop/licenses/*') -Destination $postgresDirectory

    & $jpackage --type app-image --name ShufflePix --app-version $appVersion `
        --input $inputDirectory --dest $windowsDirectory --main-jar shufflepix-desktop.jar `
        --main-class com.shufflepix.desktop.DesktopLauncher
    if ($LASTEXITCODE -ne 0) { throw 'Creating the portable Windows app failed.' }

    if ($Installer) {
        & $jpackage --type exe --name ShufflePix --app-version $appVersion `
            --app-image $appImage --dest $windowsDirectory --win-per-user-install --win-menu `
            --install-dir ShufflePixApp `
            --win-upgrade-uuid 46fc30f0-2492-4d04-a7bc-b628cf758670
        if ($LASTEXITCODE -ne 0) { throw 'Creating the Windows installer failed.' }
        Write-Host "Installer: $(Join-Path $windowsDirectory "ShufflePix-$appVersion.exe")"
    }

    Write-Host "Portable launcher: $(Join-Path $appImage 'ShufflePix.exe')"
} finally {
    $env:JAVA_HOME = $previousJavaHome
    Pop-Location
}
