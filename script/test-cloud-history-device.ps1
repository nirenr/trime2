param([switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
$cloudRepo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$cloudOut = Join-Path $cloudRepo 'app/build/cloud-history-tests'
$cloudSdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { 'D:/Android/Sdk' }
$cloudJdk = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { throw 'Set JAVA_HOME to the Android Studio JDK' }
$cloudTools = Join-Path $cloudSdk 'build-tools/35.0.0'
$cloudAndroid = Join-Path $cloudSdk 'platforms/android-35/android.jar'
$cloudAdb = Join-Path $cloudSdk 'platform-tools/adb.exe'
$cloudTarget = 'com.nirenr.round'
$cloudTests = 'com.osfans.trime.cloudhistorytests'
if ((& $cloudAdb shell pm list packages --user 0 $cloudTarget) -match '^package:') { throw "Remove the previous $cloudTarget test installation before running this isolated probe" }
if ((& $cloudAdb shell pm list packages --user 0 $cloudTests) -match '^package:') { throw "Remove the previous $cloudTests test installation before running this isolated probe" }
if (!$SkipBuild) {
    Push-Location $cloudRepo
    try { & ./gradlew.bat :app:assembleDebug -PbuildABI=arm64-v8a --console=plain; if ($LASTEXITCODE -ne 0) { throw 'App build failed' } }
    finally { Pop-Location }
}
[void][IO.Directory]::CreateDirectory($cloudOut)
foreach ($cloudDirectory in @('classes', 'dex')) { [void][IO.Directory]::CreateDirectory((Join-Path $cloudOut $cloudDirectory)) }
$cloudClasses = Join-Path $cloudRepo 'app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
& (Join-Path $cloudJdk 'javac.exe') -encoding UTF-8 -source 11 -target 11 -implicit:none -proc:none -cp "$cloudAndroid;$cloudClasses" -d (Join-Path $cloudOut 'classes') `
    (Join-Path $cloudRepo 'app/src/androidTest/java/com/osfans/trime/cloud/CloudHistoryInstrumentation.java') `
    (Join-Path $cloudRepo 'app/src/test/java/com/osfans/trime/cloud/CloudHistoryRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Device test compilation failed' }
& (Join-Path $cloudJdk 'jar.exe') cf (Join-Path $cloudOut 'tests.jar') -C (Join-Path $cloudOut 'classes') .
if ($LASTEXITCODE -ne 0) { throw 'Device test jar failed' }
& (Join-Path $cloudJdk 'java.exe') -cp (Join-Path $cloudTools 'lib/d8.jar') com.android.tools.r8.D8 --min-api 26 --lib $cloudAndroid --output (Join-Path $cloudOut 'dex') (Join-Path $cloudOut 'tests.jar')
if ($LASTEXITCODE -ne 0) { throw 'Device test dex failed' }
$cloudManifest = '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.osfans.trime.cloudhistorytests"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/><application android:debuggable="true" android:label="Cloud History Checks"/><instrumentation android:name="com.osfans.trime.cloudtest.CloudHistoryInstrumentation" android:targetPackage="com.nirenr.round"/></manifest>'
[IO.File]::WriteAllText((Join-Path $cloudOut 'AndroidManifest.xml'), $cloudManifest, [Text.UTF8Encoding]::new($false))
& (Join-Path $cloudTools 'aapt2.exe') link -I $cloudAndroid --manifest (Join-Path $cloudOut 'AndroidManifest.xml') -o (Join-Path $cloudOut 'tests-unsigned.apk')
if ($LASTEXITCODE -ne 0) { throw 'Device test manifest failed' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$cloudZip = [IO.Compression.ZipFile]::Open((Join-Path $cloudOut 'tests-unsigned.apk'), [IO.Compression.ZipArchiveMode]::Update)
try { [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($cloudZip, (Join-Path $cloudOut 'dex/classes.dex'), 'classes.dex') }
finally { $cloudZip.Dispose() }

# The equal-length replacement keeps the binary manifest and resource offsets.
# The installed input method and all of its files remain untouched.
Add-Type -TypeDefinition @'
public static class CloudHistoryProbePackage {
    public static int Replace(byte[] data, byte[] before, byte[] after) {
        if (before.Length != after.Length) throw new System.ArgumentException();
        int count = 0;
        for (int i = 0; i <= data.Length - before.Length; i++) {
            int j = 0; for (; j < before.Length && data[i + j] == before[j]; j++) {}
            if (j == before.Length) { System.Buffer.BlockCopy(after, 0, data, i, after.Length); count++; i += before.Length - 1; }
        }
        return count;
    }
}
'@
$cloudApk = Get-ChildItem (Join-Path $cloudRepo 'app/build/outputs/apk/debug') -Filter '*arm64*.apk' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$cloudApk) { throw 'No arm64 debug APK found' }
$cloudClone = Join-Path $cloudOut 'target-unsigned.apk'
if (Test-Path $cloudClone) { Remove-Item -LiteralPath $cloudClone }
$cloudSource = [IO.Compression.ZipFile]::OpenRead($cloudApk.FullName)
$cloudDestination = [IO.Compression.ZipFile]::Open($cloudClone, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($cloudEntry in $cloudSource.Entries) {
        if ($cloudEntry.FullName.StartsWith('META-INF/')) { continue }
        $cloudCompression = if ($cloudEntry.FullName -eq 'resources.arsc' -or $cloudEntry.FullName.EndsWith('.so')) { [IO.Compression.CompressionLevel]::NoCompression } else { [IO.Compression.CompressionLevel]::Optimal }
        $cloudNewEntry = $cloudDestination.CreateEntry($cloudEntry.FullName, $cloudCompression)
        $cloudIn = $cloudEntry.Open(); $cloudWriter = $cloudNewEntry.Open()
        try {
            if ($cloudEntry.FullName -in @('AndroidManifest.xml', 'resources.arsc')) {
                $cloudBuffer = [IO.MemoryStream]::new(); $cloudIn.CopyTo($cloudBuffer); $cloudBytes = $cloudBuffer.ToArray(); $cloudBuffer.Dispose()
                $cloudReplacements = [CloudHistoryProbePackage]::Replace($cloudBytes, [Text.Encoding]::UTF8.GetBytes('com.nirenr.trime'), [Text.Encoding]::UTF8.GetBytes($cloudTarget))
                $cloudReplacements += [CloudHistoryProbePackage]::Replace($cloudBytes, [Text.Encoding]::Unicode.GetBytes('com.nirenr.trime'), [Text.Encoding]::Unicode.GetBytes($cloudTarget))
                if ($cloudReplacements -lt 1) { throw "Package missing in $($cloudEntry.FullName)" }
                $cloudWriter.Write($cloudBytes, 0, $cloudBytes.Length)
            } else { $cloudIn.CopyTo($cloudWriter) }
        } finally { $cloudIn.Dispose(); $cloudWriter.Dispose() }
    }
} finally { $cloudSource.Dispose(); $cloudDestination.Dispose() }
$cloudKey = Join-Path $cloudOut 'probe.keystore'
if (!(Test-Path $cloudKey)) {
    & (Join-Path $cloudJdk 'keytool.exe') -genkeypair -noprompt -keystore $cloudKey -storepass cloud-history-probe -keypass cloud-history-probe -alias probe -dname 'CN=Local cloud history test' -keyalg RSA -validity 3650
    if ($LASTEXITCODE -ne 0) { throw 'Test key generation failed' }
}
& (Join-Path $cloudTools 'zipalign.exe') -p -f 4 $cloudClone (Join-Path $cloudOut 'target-aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'Test target alignment failed' }
foreach ($cloudKind in @('tests', 'target')) {
    $cloudUnsigned = if ($cloudKind -eq 'target') { Join-Path $cloudOut 'target-aligned.apk' } else { Join-Path $cloudOut 'tests-unsigned.apk' }
    & (Join-Path $cloudJdk 'java.exe') -jar (Join-Path $cloudTools 'lib/apksigner.jar') sign --v4-signing-enabled false --ks $cloudKey --ks-pass pass:cloud-history-probe --out (Join-Path $cloudOut "$cloudKind.apk") $cloudUnsigned
    if ($LASTEXITCODE -ne 0) { throw 'Test APK signing failed' }
}
$cloudInstalled = $false; $cloudTestInstalled = $false
try {
    & $cloudAdb install (Join-Path $cloudOut 'target.apk'); if ($LASTEXITCODE -ne 0) { throw 'Test target install failed' }; $cloudInstalled = $true
    & $cloudAdb install (Join-Path $cloudOut 'tests.apk'); if ($LASTEXITCODE -ne 0) { throw 'Instrumentation install failed' }; $cloudTestInstalled = $true
    $cloudResult = & $cloudAdb shell am instrument -w "$cloudTests/com.osfans.trime.cloudtest.CloudHistoryInstrumentation"
    $cloudResult | Write-Output
    if (($cloudResult -join "`n") -notmatch 'PASS \d+ native LevelDB') { throw 'Cloud history device regression failed' }
    & $cloudAdb pull /sdcard/Android/data/com.nirenr.round/files/cloud-history-settings.png (Join-Path $cloudOut 'settings.png')
    foreach ($cloudPhase in @('write', 'read')) {
        if ($cloudPhase -eq 'read') { & $cloudAdb shell am force-stop $cloudTarget }
        $cloudPersistence = & $cloudAdb shell am instrument -w -e persistence $cloudPhase "$cloudTests/com.osfans.trime.cloudtest.CloudHistoryInstrumentation"
        $cloudPersistence | Write-Output
        if (($cloudPersistence -join "`n") -notmatch "PASS persistence $cloudPhase") { throw 'Cloud dictionary force-stop persistence failed' }
    }
} finally {
    if ($cloudTestInstalled) { & $cloudAdb uninstall $cloudTests }
    if ($cloudInstalled) { & $cloudAdb uninstall $cloudTarget }
}
