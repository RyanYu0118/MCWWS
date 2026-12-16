Get-ChildItem tools/mcwws-*/build.ps1 | Where-Object {$_.Directory.Name -notmatch 'client|android|world-sync'} | ForEach-Object -Parallel {
 $n=$_.Directory.Name
 pwsh -NoProfile -File $_.FullName *> "_upgrade/$n.log"
 "$n $LASTEXITCODE"
} -ThrottleLimit 4
