param([ValidateSet('Install','Restore')][string]$Action = 'Install')
$ErrorActionPreference = 'Stop'
$profile = Join-Path $env:APPDATA 'ModrinthApp\profiles\Survival with Audrey'
$mods = Join-Path $profile 'mods'
$config = Join-Path $profile 'config\buildprintvoice-helper.txt'
$catalog = Join-Path $profile 'config\buildprintvoice-catalog.tsv'
$sheetPreviews = Join-Path $profile 'config\buildprintvoice-sheet-previews'
$backup = Join-Path $PSScriptRoot 'profile-backup'
$original = Get-Content (Join-Path $PSScriptRoot 'original-mod-list.json') -Raw | ConvertFrom-Json
$oldApi = 'fabric-api-0.161.0+26.3.jar'
$additions = [ordered]@{
    'fabric-api-0.167.0+26.3.jar' = 'test-instance\mods\fabric-api-0.167.0+26.3.jar'
    'buildprint-fabric-0.1.46+26.3.jar' = 'test-instance\mods\buildprint-fabric-0.1.46+26.3.jar'
    'buildprint-voice-0.1.0.jar' = 'build\libs\buildprint-voice-0.1.0.jar'
}

function Assert-OriginalFile($directory, $entry) {
    $file = Join-Path $directory $entry.Name
    if ((Get-FileHash -LiteralPath $file).Hash -ne $entry.SHA256) {
        throw "Original mod differs from manifest: $file"
    }
}

$running = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
    Where-Object { $_.CommandLine -like "*$profile*" }
if ($running) { throw 'Close Minecraft for Survival with Audrey before changing its mods.' }

if ($Action -eq 'Install') {
    if (Test-Path -LiteralPath $backup) { throw 'Profile backup already exists. Restore before reinstalling.' }
    if ((Test-Path -LiteralPath $config) -or (Test-Path -LiteralPath $catalog) -or (Test-Path -LiteralPath $sheetPreviews)) {
        throw 'A voice configuration already exists.'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'blueprint-catalog.tsv'))) {
        throw 'Missing blueprint catalog.'
    }
    foreach ($entry in $original) { Assert-OriginalFile $mods $entry }
    foreach ($name in $additions.Keys) {
        if (Test-Path -LiteralPath (Join-Path $mods $name)) { throw "Mod already installed: $name" }
        if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot $additions[$name]))) {
            throw "Missing install artifact: $name"
        }
    }
    $originalBackup = Join-Path $backup 'original-mods'
    New-Item -ItemType Directory -Path $originalBackup | Out-Null
    foreach ($entry in $original) {
        Copy-Item -LiteralPath (Join-Path $mods $entry.Name) -Destination $originalBackup
        Assert-OriginalFile $originalBackup $entry
    }
    $replaced = Join-Path $backup 'replaced'
    New-Item -ItemType Directory -Path $replaced | Out-Null
    Move-Item -LiteralPath (Join-Path $mods $oldApi) -Destination $replaced
    foreach ($name in $additions.Keys) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $additions[$name]) -Destination (Join-Path $mods $name)
    }
    New-Item -ItemType Directory -Path (Split-Path $config) -Force | Out-Null
    Set-Content -LiteralPath $config -Value $PSScriptRoot
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'blueprint-catalog.tsv') -Destination $catalog
    New-Item -ItemType Directory -Path $sheetPreviews | Out-Null
    Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'sheet-previews') -Filter '*.png' -File |
        Copy-Item -Destination $sheetPreviews
} else {
    if (-not (Test-Path -LiteralPath (Join-Path $backup "replaced\$oldApi"))) { throw 'No install to restore.' }
    foreach ($entry in $original) {
        if ($entry.Name -ne $oldApi) { Assert-OriginalFile $mods $entry }
    }
    if (Test-Path -LiteralPath (Join-Path $mods $oldApi)) { throw 'Original Fabric API already exists in mods.' }
    $parked = Join-Path $backup ('removed-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
    New-Item -ItemType Directory -Path $parked | Out-Null
    foreach ($name in $additions.Keys) {
        $installed = Join-Path $mods $name
        if (Test-Path -LiteralPath $installed) { Move-Item -LiteralPath $installed -Destination $parked }
    }
    if (Test-Path -LiteralPath $config) { Move-Item -LiteralPath $config -Destination $parked }
    if (Test-Path -LiteralPath $catalog) { Move-Item -LiteralPath $catalog -Destination $parked }
    if (Test-Path -LiteralPath $sheetPreviews) {
        $parkedPreviews = New-Item -ItemType Directory -Path (Join-Path $parked 'sheet-previews')
        foreach ($preview in (Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'sheet-previews') -Filter '*.png' -File)) {
            $installedPreview = Join-Path $sheetPreviews $preview.Name
            if (Test-Path -LiteralPath $installedPreview) {
                Move-Item -LiteralPath $installedPreview -Destination $parkedPreviews.FullName
            }
        }
        if (-not (Get-ChildItem -LiteralPath $sheetPreviews -Force)) {
            Remove-Item -LiteralPath $sheetPreviews
        }
    }
    Move-Item -LiteralPath (Join-Path $backup "replaced\$oldApi") -Destination $mods
    foreach ($entry in $original) { Assert-OriginalFile $mods $entry }
}
Get-ChildItem -LiteralPath $mods -File | Where-Object Name -match 'fabric-api|buildprint' | Select-Object Name
