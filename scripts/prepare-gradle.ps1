$ErrorActionPreference = 'Stop'
$Version = '8.13'
$ProjectRoot = Split-Path -Parent $PSScriptRoot
$CacheRoot = Join-Path $env:USERPROFILE '.gradle\linksaver-bootstrap'
$Extracted = Join-Path $CacheRoot "gradle-$Version"
$GradleBat = Join-Path $Extracted "gradle-$Version\bin\gradle.bat"
$ZipPath = Join-Path $CacheRoot "gradle-$Version-bin.zip"

New-Item -ItemType Directory -Force -Path $CacheRoot | Out-Null
if (-not (Test-Path $GradleBat)) {
    Write-Host "Downloading Gradle $Version for the LinkSaver project..." -ForegroundColor Cyan
    Invoke-WebRequest -Uri "https://services.gradle.org/distributions/gradle-$Version-bin.zip" -OutFile $ZipPath
    Write-Host 'Extracting Gradle...' -ForegroundColor Cyan
    Expand-Archive -LiteralPath $ZipPath -DestinationPath $Extracted -Force
}
if (-not (Test-Path $GradleBat)) { throw "Gradle executable was not found at $GradleBat" }
Write-Host 'Generating standard Gradle Wrapper files...' -ForegroundColor Cyan
Push-Location $ProjectRoot
try {
    & $GradleBat wrapper --gradle-version $Version --distribution-type bin
    if ($LASTEXITCODE -ne 0) { throw "Gradle wrapper task failed with exit code $LASTEXITCODE" }
} finally { Pop-Location }
Write-Host 'Wrapper generation complete.' -ForegroundColor Green
