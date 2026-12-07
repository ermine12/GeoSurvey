# Build from any directory using the project's pinned Gradle wrapper.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$originalJavaHome = $env:JAVA_HOME
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if (!$env:JAVA_HOME -or !(Test-Path (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) {
        $compiler = (Get-Command javac.exe -CommandType Application -ErrorAction Stop).Source
        $env:JAVA_HOME = Split-Path (Split-Path $compiler)
    }
    & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
    $result = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $originalJavaHome
    Pop-Location
}
exit $result
