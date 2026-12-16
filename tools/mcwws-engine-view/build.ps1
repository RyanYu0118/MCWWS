$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $game = if ($env:MCWWS_MC_ROOT) { $env:MCWWS_MC_ROOT } else { 'D:/Minecraft/游戏主体/.minecraft' }
    $jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Java/jdk-25.0.2' }
    . ../scripts/mcwws-jar-name.ps1
    $paths = Get-McwwsClientJarPaths -ProjectRoot $PSScriptRoot -ModName MCWWS_EngineView -ResourcesDir "$PSScriptRoot/src/main/resources"
    $lib = '../mcwws-axiom-survival-client/lib'
    $cp = @("$game/versions/26.3/26.3.jar","$game/mods/sodium-fabric-0.9.4+mc26.3.jar","$lib/*","$lib/extracted/*")
    foreach ($name in 'joml','brigadier','datafixerupper','fastutil','asm') {
        $cp += (Get-ChildItem "$game/libraries" -Recurse -Filter "$name-*.jar" | Where-Object Name -Match "^$name-[0-9]" | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
    }
    New-Item build/classes -ItemType Directory -Force | Out-Null
    python mesh.py
    if ($LASTEXITCODE) { throw 'mesh failed' }
    & "$jdk/bin/javac.exe" -encoding UTF-8 -proc:none -cp ($cp -join ';') -d build/classes @(Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
    if ($LASTEXITCODE) { throw 'compile failed' }
    & "$jdk/bin/jar.exe" cf $paths.JarOut -C build/classes . -C src/main/resources .
    if ($LASTEXITCODE) { throw 'pack failed' }
} finally { Pop-Location }
