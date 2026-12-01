[CmdletBinding()]
param(
    [ValidateSet('webview', 'gecko', 'both')]
    [string] $Flavor = 'both',
    [switch] $Verify
)

$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if (-not $env:JAVA_HOME) {
        $studioJbr = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
        if (!(Test-Path -LiteralPath (Join-Path $studioJbr 'bin\java.exe'))) {
            throw 'Set JAVA_HOME to JDK 17+ or install Android Studio.'
        }
        $env:JAVA_HOME = $studioJbr
    }
    if (-not $env:ANDROID_HOME) {
        $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
    }
    $flavors = if ($Flavor -eq 'both') { 'Webview', 'Gecko' } else {
        (Get-Culture).TextInfo.ToTitleCase($Flavor)
    }
    $tasks = foreach ($engine in $flavors) {
        ":app:assemble${engine}Debug"
        if ($Verify) {
            ":app:test${engine}DebugUnitTest"
            ":app:lint${engine}Debug"
        }
    }
    & .\gradlew.bat @tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
