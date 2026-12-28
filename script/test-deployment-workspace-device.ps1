param([string]$Serial = '28091FDH300JDQ')
$ErrorActionPreference = 'Stop'
$deployRepo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$deployOut = Join-Path $deployRepo 'app/build/operation-tests/device'
$deployJdk = 'D:/Program Files/Android/Android Studio/jbr/bin'
$deployTools = 'D:/Android/Sdk/build-tools/35.0.0'
$deployAndroid = 'D:/Android/Sdk/platforms/android-35/android.jar'
$deployAdb = 'D:/Android/Sdk/platform-tools/adb.exe'
$deployPackage = 'com.osfans.trime.deploymenttest'
$deployExisting = & $deployAdb -s $Serial shell pm list packages $deployPackage
if ($LASTEXITCODE -ne 0) { throw 'Unable to query test device' }
if ($deployExisting -contains "package:$deployPackage") { throw "Preserve existing package: $deployPackage" }
foreach ($deployDir in @($deployOut, "$deployOut/classes", "$deployOut/dex")) { [void][IO.Directory]::CreateDirectory($deployDir) }
$deployManifest = '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.osfans.trime.deploymenttest"><uses-sdk android:minSdkVersion="33" android:targetSdkVersion="35"/><application android:label="Deployment workspace tests" android:debuggable="true"/><instrumentation android:name="com.osfans.trime.core.DeploymentWorkspaceInstrumentation" android:targetPackage="com.osfans.trime.deploymenttest"/></manifest>'
[IO.File]::WriteAllText("$deployOut/AndroidManifest.xml", $deployManifest)
& "$deployJdk/javac.exe" -encoding UTF-8 -source 11 -target 11 -Xlint:-options -implicit:none -proc:none -cp $deployAndroid -d "$deployOut/classes" `
    "$deployRepo/app/src/main/java/com/osfans/trime/core/DeploymentWorkspace.java" `
    "$deployRepo/app/src/main/java/com/osfans/trime/core/RimeDispatcher.java" `
    "$deployRepo/app/src/test/java/com/osfans/trime/core/DeploymentWorkspaceRegression.java" `
    "$deployRepo/app/src/test/device/com/osfans/trime/core/DeploymentWorkspaceInstrumentation.java"
if ($LASTEXITCODE -ne 0) { throw 'Device regression compilation failed' }
& "$deployJdk/jar.exe" cf "$deployOut/tests.jar" -C "$deployOut/classes" .
if ($LASTEXITCODE -ne 0) { throw 'Device regression jar failed' }
& "$deployJdk/java.exe" -cp "$deployTools/lib/d8.jar" com.android.tools.r8.D8 --min-api 33 --lib $deployAndroid --output "$deployOut/dex" "$deployOut/tests.jar"
if ($LASTEXITCODE -ne 0) { throw 'Device regression dex failed' }
& "$deployTools/aapt2.exe" link -I $deployAndroid --manifest "$deployOut/AndroidManifest.xml" -o "$deployOut/tests-unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw 'Device regression manifest failed' }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$deployZip = [IO.Compression.ZipFile]::Open("$deployOut/tests-unsigned.apk", [IO.Compression.ZipArchiveMode]::Update)
try { [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($deployZip, "$deployOut/dex/classes.dex", 'classes.dex') } finally { $deployZip.Dispose() }
& "$deployTools/zipalign.exe" -p -f 4 "$deployOut/tests-unsigned.apk" "$deployOut/tests-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'Device regression alignment failed' }
& "$deployJdk/java.exe" -jar "$deployTools/lib/apksigner.jar" sign --v4-signing-enabled false --ks "$env:USERPROFILE/.android/debug.keystore" --ks-pass pass:android --out "$deployOut/tests.apk" "$deployOut/tests-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'Device regression signing failed' }
$deployInstalled = $false
try {
    & $deployAdb -s $Serial install "$deployOut/tests.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Device regression install failed' }
    $deployInstalled = $true
    $deployResult = & $deployAdb -s $Serial shell am instrument -w "$deployPackage/com.osfans.trime.core.DeploymentWorkspaceInstrumentation"
    $deployResult | Tee-Object -FilePath "$deployOut/instrumentation.log"
    if ($LASTEXITCODE -ne 0 -or ($deployResult -join "`n") -notmatch 'PASS deployment workspace device regression') { throw 'Device regression failed' }
} finally {
    if ($deployInstalled) { & $deployAdb -s $Serial uninstall $deployPackage }
}
