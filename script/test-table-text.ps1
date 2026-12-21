$ErrorActionPreference='Stop'
$tableRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$tableClasses=Join-Path $tableRoot 'app/build/table-text-tests/classes'
[void][IO.Directory]::CreateDirectory($tableClasses)
$tableJavac=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/javac.exe'}else{'javac'}
$tableJava=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java'}
& $tableJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $tableClasses `
    (Join-Path $tableRoot 'app/src/main/java/com/osfans/trime/util/MathText.java') `
    (Join-Path $tableRoot 'app/src/main/java/com/osfans/trime/util/TableText.java') `
    (Join-Path $tableRoot 'app/src/test/java/com/osfans/trime/util/TableTextRegression.java')
if($LASTEXITCODE -ne 0){throw 'Table text regression compilation failed'}
& $tableJava -ea -cp $tableClasses com.osfans.trime.util.TableTextRegression
if($LASTEXITCODE -ne 0){throw 'Table text regression failed'}
