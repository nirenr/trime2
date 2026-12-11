$ErrorActionPreference = 'Stop'
$taskRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskOutput = Join-Path $taskRoot 'app/build/saved-log-tests'
$taskClasses = Join-Path $taskOutput 'classes'
[void][IO.Directory]::CreateDirectory($taskClasses)
$taskJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$taskJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $taskJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $taskClasses `
    (Join-Path $taskRoot 'app/src/main/java/com/osfans/trime/logs/SavedLogStore.java') `
    (Join-Path $taskRoot 'app/src/test/java/com/osfans/trime/logs/SavedLogStoreRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Saved log regression compilation failed' }
& $taskJava -ea -cp $taskClasses com.osfans.trime.logs.SavedLogStoreRegression $taskOutput
if ($LASTEXITCODE -ne 0) { throw 'Saved log regression failed' }
