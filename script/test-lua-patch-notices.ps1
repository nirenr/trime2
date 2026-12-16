$ErrorActionPreference = 'Stop'
$taskRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskOutput = Join-Path $taskRoot 'app/build/patch-notice-tests'
$taskClasses = Join-Path $taskOutput 'classes'
$taskAppClasses = Join-Path $taskRoot 'app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
if (!(Test-Path -LiteralPath (Join-Path $taskAppClasses 'com/osfans/trime/editor/LuaPatchManager.class'))) {
    throw 'Run .\gradlew.bat :app:compileDebugJavaWithJavac before this regression.'
}
[void][IO.Directory]::CreateDirectory($taskClasses)
$taskJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$taskJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $taskJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp $taskAppClasses -d $taskClasses `
    (Join-Path $taskRoot 'app/src/main/java/com/osfans/trime/editor/LuaPatchManager.java') `
    (Join-Path $taskRoot 'app/src/main/java/com/osfans/trime/editor/LuaPatchInfo.java') `
    (Join-Path $taskRoot 'app/src/main/java/com/osfans/trime/editor/LuaSourceMerger.java') `
    (Join-Path $taskRoot 'app/src/test/java/com/osfans/trime/editor/LuaPatchNoticeRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Lua patch notice regression compilation failed' }
& $taskJava -ea -cp "$taskClasses;$taskAppClasses" com.osfans.trime.editor.LuaPatchNoticeRegression $taskOutput
if ($LASTEXITCODE -ne 0) { throw 'Lua patch notice regression failed' }
