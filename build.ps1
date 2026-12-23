param([string]$Sdk="$env:LOCALAPPDATA\Android\Sdk",[string]$Store="$env:USERPROFILE\.android\debug.keystore")
$ErrorActionPreference="Stop"
Set-Location -LiteralPath $PSScriptRoot
$tools=Join-Path $Sdk "build-tools\35.0.0"
$android=Join-Path $Sdk "platforms\android-35\android.jar"
function Invoke-BuildStep([string]$exe) {
    & $exe @args
    if ($LASTEXITCODE -ne 0) {throw "Build failed in $exe"}
}
if (!(Test-Path -LiteralPath $Store)) {throw "Generate an Android debug keystore first. See README.md."}
# Temporary folders from earlier (also failed) builds.
Get-ChildItem build -Directory -ErrorAction SilentlyContinue | Where-Object {$_.Name -match '^[0-9a-f]{32}$'} | Remove-Item -Recurse -Force
$build="build\"+[guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Path $build -Force | Out-Null
Copy-Item -LiteralPath $android -Destination "$build\android.jar"
Copy-Item -LiteralPath "$tools\core-lambda-stubs.jar" -Destination $build
$android="$build\android.jar"
Invoke-BuildStep "$tools\aapt2.exe" compile --dir res -o "$build\resources.zip"
foreach ($app in @("CarBridge","CarBridgeClient")) {
    $src=if($app -eq "CarBridge"){"."}else{"client"}
    $dir="$build\$app"
    New-Item -ItemType Directory -Path "$dir\java","$dir\classes","$dir\dex" -Force | Out-Null
    Invoke-BuildStep "$tools\aapt2.exe" link -o "$dir\base.apk" -I $android --manifest "$src\AndroidManifest.xml" --java "$dir\java" "$build\resources.zip"
    $files=(Get-ChildItem -Path "$src\src","$dir\java" -Recurse -File -Filter *.java).FullName
    Invoke-BuildStep javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$android;$build\core-lambda-stubs.jar" -d "$dir\classes" @files
    Invoke-BuildStep jar cf "$dir\classes.jar" -C "$dir\classes" .
    Invoke-BuildStep "$tools\d8.bat" --min-api 26 --lib $android --output "$dir\dex" "$dir\classes.jar"
    Invoke-BuildStep jar uf "$dir\base.apk" -C "$dir\dex" classes.dex
    Invoke-BuildStep "$tools\zipalign.exe" -f 4 "$dir\base.apk" "$dir\aligned.apk"
    Invoke-BuildStep "$tools\apksigner.bat" sign --ks $Store --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out "$app.apk" "$dir\aligned.apk"
    Invoke-BuildStep "$tools\apksigner.bat" verify --verbose "$app.apk"
    Invoke-BuildStep "$tools\zipalign.exe" -c 4 "$app.apk"
    Get-FileHash "$app.apk" | Format-List
}
Remove-Item -Recurse -Force $build -ErrorAction SilentlyContinue
