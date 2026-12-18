$ErrorActionPreference='Stop'
$cloudRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$cloudClasses=Join-Path $cloudRoot 'app/build/cloud-input-tests/local-classes'
[void][IO.Directory]::CreateDirectory($cloudClasses)
$cloudJavac=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/javac.exe'}else{'javac'}
$cloudJava=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java'}
& $cloudJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $cloudClasses `
    (Join-Path $cloudRoot 'app/src/main/java/com/osfans/trime/cloud/CloudInputController.java') `
    (Join-Path $cloudRoot 'app/src/main/java/com/osfans/trime/cloud/CloudCandidateFilter.java') `
    (Join-Path $cloudRoot 'app/src/test/java/com/osfans/trime/cloud/CloudInputRegression.java')
if($LASTEXITCODE -ne 0){throw 'Cloud input regression compilation failed'}
& $cloudJava -ea -cp $cloudClasses com.osfans.trime.cloud.CloudInputRegression
if($LASTEXITCODE -ne 0){throw 'Cloud input regression failed'}
& $cloudJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $cloudClasses `
    (Join-Path $cloudRoot 'app/src/main/java/com/osfans/trime/cloud/CloudHistoryDocument.java') `
    (Join-Path $cloudRoot 'app/src/test/java/com/osfans/trime/cloud/CloudHistoryRegression.java')
if($LASTEXITCODE -ne 0){throw 'Cloud history document compilation failed'}
& $cloudJava -ea -cp $cloudClasses com.osfans.trime.cloud.CloudHistoryRegression
if($LASTEXITCODE -ne 0){throw 'Cloud history regression failed'}
$cloudAppClasses=Join-Path $cloudRoot 'app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
if(Test-Path (Join-Path $cloudAppClasses 'com/osfans/trime/editor/MenuButtonConfig.class')){
    & $cloudJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp $cloudAppClasses -d $cloudClasses `
        (Join-Path $cloudRoot 'app/src/test/java/com/osfans/trime/editor/MenuButtonStateRegression.java')
    if($LASTEXITCODE -ne 0){throw 'Menu cloud switch regression compilation failed'}
    & $cloudJava -ea -cp "$cloudClasses;$cloudAppClasses" com.osfans.trime.editor.MenuButtonStateRegression
    if($LASTEXITCODE -ne 0){throw 'Menu cloud switch regression failed'}
}
