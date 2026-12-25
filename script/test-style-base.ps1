$ErrorActionPreference = 'Stop'
$styleRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$styleAppClasses = Join-Path $styleRoot 'app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
if (!(Test-Path -LiteralPath (Join-Path $styleAppClasses 'com/osfans/trime/theme/StyleBase.class'))) { throw 'Run .\gradlew.bat :app:compileDebugJavaWithJavac before this regression.' }
$styleClasses = Join-Path $styleRoot 'app/build/style-base-check/tests'
[void][IO.Directory]::CreateDirectory($styleClasses)
$styleJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$styleJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $styleJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp $styleAppClasses -d $styleClasses (Join-Path $styleRoot 'app/src/test/java/com/osfans/trime/theme/StyleBaseRegression.java') (Join-Path $styleRoot 'app/src/test/java/com/osfans/trime/editor/StyleBaseEditorRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Style base regression compilation failed' }
foreach ($styleTest in @('com.osfans.trime.theme.StyleBaseRegression', 'com.osfans.trime.editor.StyleBaseEditorRegression')) {
    & $styleJava -ea -cp "$styleClasses;$styleAppClasses" $styleTest $styleRoot
    if ($LASTEXITCODE -ne 0) { throw "Style base regression failed: $styleTest" }
}
