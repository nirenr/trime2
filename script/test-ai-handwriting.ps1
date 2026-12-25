$ErrorActionPreference = 'Stop'
$inkRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$inkClasses = Join-Path $inkRoot 'app/build/ai-handwriting-tests/classes'
[void][IO.Directory]::CreateDirectory($inkClasses)
$inkGradle = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$inkGson = Get-ChildItem (Join-Path $inkGradle 'caches/modules-2/files-2.1/com.google.code.gson/gson') -Recurse -Filter '*.jar' | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' } | Sort-Object FullName | Select-Object -Last 1
if (!$inkGson) { throw 'Build the app first to resolve Gson.' }
$inkJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$inkJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $inkJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp $inkGson.FullName -d $inkClasses `
    (Join-Path $inkRoot 'app/src/main/java/com/osfans/trime/handwriting/HandwritingResult.java') `
    (Join-Path $inkRoot 'app/src/test/java/com/osfans/trime/handwriting/HandwritingResultRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Handwriting regression compilation failed' }
& $inkJava -ea -cp "$inkClasses;$($inkGson.FullName)" com.osfans.trime.handwriting.HandwritingResultRegression
if ($LASTEXITCODE -ne 0) { throw 'Handwriting recognition result regression failed' }
