# Builds the agent and the phone app and publishes them as a GitHub release.
# Installed agents and phones see it within 6 hours (or right away via "Перевірити оновлення").
#
#   1. bump the version in agent/MoniTool.Agent.csproj (<Version>) and android/app/build.gradle.kts (appVersion)
#   2. commit and push
#   3. powershell -File tools/release.ps1 -Notes "What changed, one line per item"
#
# Needs: .NET 8 SDK, Android Studio (its JDK), gh logged in.
param(
    [Parameter(Mandatory)][string]$Notes,
    [switch]$Draft
)
# Native tools write progress to stderr, which Windows PowerShell turns into errors under 'Stop':
# exit codes are checked by hand instead.
$ErrorActionPreference = 'Continue'
$root = Split-Path $PSScriptRoot -Parent

$agentVer = ([xml](Get-Content "$root/agent/MoniTool.Agent.csproj")).Project.PropertyGroup.Version | Where-Object { $_ } | Select-Object -First 1
$appVer = (Select-String -Path "$root/android/app/build.gradle.kts" -Pattern 'val appVersion = "(.+)"').Matches[0].Groups[1].Value
if ($agentVer -ne $appVer) { throw "Versions differ: agent $agentVer, app $appVer" }
$tag = "v$appVer"
if (git -C $root status --porcelain) { throw "Commit your changes first: the release is built from the pushed commit" }
gh release view $tag *> $null
if ($LASTEXITCODE -eq 0) { throw "$tag already exists: bump the version" }

Write-Host "== agent $agentVer"
# a folder per version: the agent you are running from dist/ keeps its exe locked
$agentOut = "$root/dist/agent-$agentVer"
dotnet publish "$root/agent" -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true `
    -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -o $agentOut
if ($LASTEXITCODE) { throw "agent build failed" }

Write-Host "== phone $appVer"
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr" }
Push-Location "$root/android"
try { ./gradlew.bat assembleGithubRelease -q; if ($LASTEXITCODE) { throw "app build failed" } } finally { Pop-Location }
New-Item -ItemType Directory -Force "$root/dist/phone" -ErrorAction Stop | Out-Null
Copy-Item "$root/android/app/build/outputs/apk/github/release/app-github-release.apk" "$root/dist/phone/MoniTool.apk" -Force -ErrorAction Stop

Write-Host "== GitHub release $tag"
$ghArgs = @($tag, "$root/dist/phone/MoniTool.apk", "$agentOut/MoniToolAgent.exe",
    '--title', "MoniTool $appVer", '--notes', $Notes, '--target', (git -C $root rev-parse HEAD))
if ($Draft) { $ghArgs += '--draft' }
gh release create @ghArgs
if ($LASTEXITCODE) { throw "gh release create failed" }
