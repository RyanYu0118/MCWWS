$ErrorActionPreference = 'Stop'
$repo = Split-Path (Split-Path $PSScriptRoot)
. (Join-Path $repo 'tools/scripts/mcwws-jar-name.ps1')
$resources = Join-Path $PSScriptRoot 'src/main/resources'
$paths = Get-McwwsClientJarPaths -ProjectRoot $PSScriptRoot -ModName 'MCWWS_SingleplayerBuilder' -ResourcesDir $resources
$lib = Join-Path $repo 'tools/mcwws-axiom-survival-client/lib'
$dependencies = Get-ChildItem (Join-Path $repo 'libraries') -Recurse -File -Filter '*.jar' |
    Where-Object { $_.Name -match '^(gson-2\.14|datafixerupper-|brigadier-|fastutil-)' }
$mixin = Get-Item (Join-Path $lib 'sponge-mixin-*.jar')
$classPath = (@("$lib/minecraft-client-26.3.jar", "$lib/fabric-loader-0.19.5.jar") + $mixin.FullName + $dependencies.FullName) -join ';'
$javaBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { 'C:/Program Files/Java/jdk-25.0.2/bin' }
$classes = Join-Path $paths.BuildDir ('classes-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources = @(Get-ChildItem (Join-Path $PSScriptRoot 'src/main/java') -Recurse -Filter '*.java' | ForEach-Object FullName)
& "$javaBin/javac.exe" -encoding UTF-8 -proc:none -cp $classPath -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
& "$javaBin/jar.exe" --create --file $paths.JarOut -C $classes . -C $resources .
if ($LASTEXITCODE -ne 0) { throw 'Packaging failed' }
Get-Item -LiteralPath $paths.JarOut
