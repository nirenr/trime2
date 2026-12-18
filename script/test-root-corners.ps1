$ErrorActionPreference = 'Stop'
$roundRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$roundAppClasses = Join-Path $roundRoot 'app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
if (!(Test-Path -LiteralPath (Join-Path $roundAppClasses 'com/osfans/trime/editor/PaletteProperties.class'))) {
    throw 'Run .\gradlew.bat :app:compileDebugJavaWithJavac before this regression.'
}
$roundClasses = Join-Path $roundRoot 'app/build/round-corner-check/local-classes'
[void][IO.Directory]::CreateDirectory($roundClasses)
$roundJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$roundJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $roundJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp $roundAppClasses -d $roundClasses `
    (Join-Path $roundRoot 'app/src/test/java/com/osfans/trime/editor/RootCornerPropertiesRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Root corner property regression compilation failed' }
& $roundJava -ea -cp "$roundClasses;$roundAppClasses" com.osfans.trime.editor.RootCornerPropertiesRegression
if ($LASTEXITCODE -ne 0) { throw 'Root corner property regression failed' }
