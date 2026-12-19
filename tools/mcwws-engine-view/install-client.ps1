$ErrorActionPreference = 'Stop'
$game = if ($env:MCWWS_MC_ROOT) { $env:MCWWS_MC_ROOT } else { 'D:/Minecraft/游戏主体/.minecraft' }
$mods = Join-Path $game 'mods'
$jar = Get-Item -LiteralPath (Join-Path $PSScriptRoot 'build/MCWWS_EngineView-1.1.1.jar')
$destination = Join-Path $mods $jar.Name
$expected = (Get-FileHash -LiteralPath $jar.FullName).Hash
$old = Join-Path $mods 'MCWWS_EngineView-1.1.0.jar'
$parked = "$old.disabled"

if (Test-Path -LiteralPath $destination) {
    if ((Get-FileHash -LiteralPath $destination).Hash -eq $expected -and !(Test-Path -LiteralPath $old)) {
        Write-Host 'EngineView 1.1.1 is already installed.'
        return
    }
    throw "Existing destination differs or both versions are active: $destination"
}
$parkedOld = $false
if (Test-Path -LiteralPath $old) {
    if (Test-Path -LiteralPath $parked) { throw "Backup already exists: $parked" }
    try { Move-Item -LiteralPath $old -Destination $parked }
    catch { throw 'Exit Minecraft before installing EngineView 1.1.1. The old mod is still in place.' }
    $parkedOld = $true
}
try {
    Copy-Item -LiteralPath $jar.FullName -Destination $destination
    if ((Get-FileHash -LiteralPath $destination).Hash -ne $expected) { throw 'JAR hash mismatch' }
} catch {
    if (Test-Path -LiteralPath $destination) {
        Move-Item -LiteralPath $destination -Destination "$destination.failed"
    }
    if ($parkedOld) { Move-Item -LiteralPath $parked -Destination $old }
    throw
}
Write-Host 'EngineView 1.1.1 installed and verified.'
