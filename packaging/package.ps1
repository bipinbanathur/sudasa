# Builds dist\SuDasa, a folder with SuDasa.exe and its own Java runtime (made with jlink through jpackage).
# Needs JDK 25 or later and Maven on the PATH. Run from any folder:  powershell -File packaging\package.ps1
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
function Run { param([string]$Exe, [string[]]$Arguments) & $Exe @Arguments; if ($LASTEXITCODE) { throw "$Exe failed with code $LASTEXITCODE" } }

$java = [int](((& jlink --version) -split '[.-]')[0])
if ($java -lt 25) { throw "SuDasa needs JDK 25 or later to build, and this is JDK $java. Install a newer one and put it first on the PATH." }

Run 'mvn' @('-B', '-ntp', 'clean', 'package')
$version = ([xml](Get-Content pom.xml)).project.version
Copy-Item "sudasa-app\target\sudasa-app-$version.jar" sudasa-app\target\modules
if (Test-Path dist) { Remove-Item dist -Recurse -Force }
Run 'jpackage' @('--type', 'app-image', '--name', 'SuDasa', '--app-version', $version, '--dest', 'dist',
    '--module-path', 'sudasa-app\target\modules', '--module', 'sudasa.app/sudasa.app.Main',
    '--add-modules', 'jdk.localedata',
    '--jlink-options', '--strip-debug --no-header-files --no-man-pages --include-locales=en,hi',
    '--java-options', '--enable-native-access=javafx.graphics,javafx.web,org.xerial.sqlitejdbc',
    '--icon', 'packaging\icon.ico')
Write-Host "Ready: $(Resolve-Path dist\SuDasa\SuDasa.exe)"
