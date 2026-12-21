$ErrorActionPreference='Stop'
$mathRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$mathClasses=Join-Path $mathRoot 'app/build/math-text-tests/classes'
[void][IO.Directory]::CreateDirectory($mathClasses)
$mathJavac=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/javac.exe'}else{'javac'}
$mathJava=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java'}
& $mathJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $mathClasses `
    (Join-Path $mathRoot 'app/src/main/java/com/osfans/trime/util/MathText.java') `
    (Join-Path $mathRoot 'app/src/test/java/com/osfans/trime/util/MathTextRegression.java')
if($LASTEXITCODE -ne 0){throw 'Math text regression compilation failed'}
& $mathJava -ea -cp $mathClasses com.osfans.trime.util.MathTextRegression
if($LASTEXITCODE -ne 0){throw 'Math text regression failed'}
