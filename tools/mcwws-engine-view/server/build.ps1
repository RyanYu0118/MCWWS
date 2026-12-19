$ErrorActionPreference='Stop'
Push-Location "$PSScriptRoot/../../.."
try {
    . ./tools/scripts/mcwws-jar-name.ps1
    $bin='C:/Program Files/Java/jdk-25.0.2/bin'
    $out='tools/mcwws-engine-view/build/agent'
    $paper='versions/26.3/paper-26.3.jar'
    $agent=Get-McwwsJarFileName -Name MCWWS_EngineTicks -Version 1.1.0
    New-Item $out -Force -ItemType Directory | Out-Null
    $deps = (Get-ChildItem libraries -Filter *.jar -Recurse | ForEach-Object { Resolve-Path $_.FullName -Relative }) -join ';'
    & "$bin/javac.exe" -proc:none -cp "$paper;$deps" -d $out "$PSScriptRoot/HeightPolicy.java" "$PSScriptRoot/EngineAgent.java"
    if ($LASTEXITCODE) {throw 'compile failed'}
    'Premain-Class: EngineAgent' | Set-Content "$out/MANIFEST.MF" -Encoding ascii
    python -c "import hashlib,zipfile;print(hashlib.sha256(zipfile.ZipFile('$paper').read('net/minecraft/server/level/ServerLevel.class')).hexdigest())" | Set-Content "$out/server.sha256" -Encoding ascii
    python -c "import hashlib,zipfile;print(hashlib.sha256(zipfile.ZipFile('$paper').read('net/minecraft/world/ticks/LevelTicks.class')).hexdigest())" | Set-Content "$out/ticks.sha256" -Encoding ascii
    & "$bin/jar.exe" cfm "$out/../$agent" "$out/MANIFEST.MF" -C $out EngineAgent.class -C $out HeightPolicy.class -C $out server.sha256 -C $out ticks.sha256
    if ($LASTEXITCODE) {throw 'pack failed'}
    & "$bin/java.exe" "-javaagent:$out/../$agent" -cp "$out/../$agent;$paper;$deps" EngineAgent $paper
    if ($LASTEXITCODE) {throw 'verification failed'}
} finally { Pop-Location }



