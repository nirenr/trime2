$ErrorActionPreference = 'Stop'
$taskRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskClasses = Join-Path $taskRoot 'app/build/operation-tests/classes'
[void][IO.Directory]::CreateDirectory($taskClasses)
$taskJavac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { 'javac' }
$taskJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
$taskCore = Join-Path $taskRoot 'app/src/main/java/com/osfans/trime/core'
& $taskJavac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -d $taskClasses `
    (Join-Path $taskCore 'RimeOperationController.java') `
    (Join-Path $taskCore 'RimeOperationLog.java') `
    (Join-Path $taskCore 'DeploymentWorkspace.java') `
    (Join-Path $taskCore 'RimeDispatcher.java') `
    (Join-Path $taskRoot 'app/src/test/java/com/osfans/trime/core/DeploymentWorkspaceRegression.java') `
    (Join-Path $taskCore 'UserDataSync.java') `
    (Join-Path $taskCore 'RimeOperationNoticeState.java') `
    (Join-Path $taskRoot 'app/src/test/java/com/osfans/trime/core/RimeOperationRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Operation regression compilation failed' }
& $taskJava -ea -cp $taskClasses com.osfans.trime.core.RimeOperationRegression
if ($LASTEXITCODE -ne 0) { throw 'Operation regression failed' }
& $taskJava -ea -cp $taskClasses com.osfans.trime.core.DeploymentWorkspaceRegression
if ($LASTEXITCODE -ne 0) { throw 'Deployment workspace regression failed' }
