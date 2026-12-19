$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $game = if ($env:MCWWS_MC_ROOT) { $env:MCWWS_MC_ROOT } else { 'D:/Minecraft/游戏主体/.minecraft' }
    $jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Java/jdk-25.0.2' }
    . ../scripts/mcwws-jar-name.ps1
    $paths = Get-McwwsClientJarPaths -ProjectRoot $PSScriptRoot -ModName MCWWS_EngineView -ResourcesDir "$PSScriptRoot/src/main/resources"
    $lib = '../mcwws-axiom-survival-client/lib'
    $cp = @("$game/versions/26.3/26.3.jar","$game/mods/sodium-fabric-0.9.4+mc26.3.jar","$lib/*","$lib/extracted/*")
    $dh = Get-ChildItem "$game/mods" -Filter 'DistantHorizons-3.4.1-26.3-*.jar' | Select-Object -First 1
    if (!$dh) { throw 'Distant Horizons 3.4.1 is required to build the optional compatibility hook' }
    $cp += $dh.FullName
    foreach ($name in 'joml','brigadier','datafixerupper','fastutil','asm') {
        $cp += (Get-ChildItem "$game/libraries" -Recurse -Filter "$name-*.jar" | Where-Object Name -Match "^$name-[0-9]" | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
    }
    $classes = Join-Path ([IO.Path]::GetTempPath()) ("mcwws-engine-" + [guid]::NewGuid())
    New-Item -Path $classes -ItemType Directory -Force | Out-Null
    python mesh.py $classes
    if ($LASTEXITCODE) { throw 'mesh failed' }
    & "$jdk/bin/javac.exe" -encoding UTF-8 -proc:none -cp ($cp -join ';') -d $classes @(Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
    if ($LASTEXITCODE) { throw 'compile failed' }
    & "$jdk/bin/jar.exe" cf $paths.JarOut -C $classes . -C src/main/resources .
    if ($LASTEXITCODE) { throw 'pack failed' }
} finally { Pop-Location }


