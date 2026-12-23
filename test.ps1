$ErrorActionPreference="Stop"
Set-Location -LiteralPath $PSScriptRoot
$classes=New-Item -ItemType Directory -Force -Path build\tests
$src="src\dev\car\bridge"
$tests=(Get-ChildItem tests -Recurse -File -Filter *.java).FullName
$tests+=Join-Path (Get-Location) "$src\CamryCodes.java"
javac -encoding UTF-8 -d $classes.FullName "$src\BoxFrames.java" "$src\SignalTrial.java" "$src\Obd.java" "$src\Car.java" "$src\Elm.java" "$src\JanFrames.java" "$src\UnitFrames.java" "$src\CarList.java" "$src\Unified.java" "$src\Sensors.java" "$src\HiworldFrames.java" "$src\FlowRouter.java" "$src\FlowLearner.java" "$src\ScreenFlow.java" "$src\FuelRouter.java" "$src\NumberLearner.java" "$src\SpeedMix.java" "$src\CarHold.java" "$src\TyreScreen.java" @tests
if ($LASTEXITCODE) {throw "Test compile failed"}
java -cp $classes.FullName dev.car.bridge.Checks
if ($LASTEXITCODE) {throw "Checks failed"}
