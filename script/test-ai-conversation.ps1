$ErrorActionPreference='Stop'
$chatRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$chatClasses=Join-Path $chatRoot 'app/build/ai-conversation-tests/classes'
[void][IO.Directory]::CreateDirectory($chatClasses)
$chatJavac=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/javac.exe'}else{'javac'}
$chatJava=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java'}
& $chatJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $chatClasses `
    (Join-Path $chatRoot 'app/src/main/java/com/osfans/trime/util/AiConversation.java') `
    (Join-Path $chatRoot 'app/src/test/java/com/osfans/trime/util/AiConversationRegression.java')
if($LASTEXITCODE -ne 0){throw 'AI conversation regression compilation failed'}
& $chatJava -ea -cp $chatClasses com.osfans.trime.util.AiConversationRegression
if($LASTEXITCODE -ne 0){throw 'AI conversation regression failed'}
