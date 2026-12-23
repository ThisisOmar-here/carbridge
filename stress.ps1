param([string]$hours="24")
$ErrorActionPreference="Stop"
Set-Location -LiteralPath $PSScriptRoot
& pwsh -NoProfile -File test.ps1
if ($LASTEXITCODE) {throw "Tests failed"}
java -Xmx512m -cp build\tests dev.car.bridge.BigStress $hours
if ($LASTEXITCODE) {throw "Big stress failed"}
