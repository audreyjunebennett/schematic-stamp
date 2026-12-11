param(
    [Parameter(Mandatory)][ValidateSet('Minimal','Profile')][string]$Mode,
    [switch]$DisableShaders,
    [string]$Profile = (Join-Path $env:APPDATA 'ModrinthApp\profiles\Survival with Audrey')
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $activeMinecraft = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
        Where-Object { $_.CommandLine -and ($_.CommandLine.Contains($Profile, [StringComparison]::OrdinalIgnoreCase) -or $_.CommandLine.Contains('-Dbuildprintvoice.memoryLab=')) }
    if ($activeMinecraft) { throw 'Close the live profile or previous memory lab before starting another run.' }
    $variant = if ($DisableShaders) { '-no-shaders' } else { '' }
    $runName = 'memory-' + $Mode.ToLowerInvariant() + $variant + '-' + (Get-Date -Format yyyyMMdd-HHmmss) + '-test-instance'
    $run = (New-Item -ItemType Directory $runName).FullName
    foreach ($directory in 'mods','config','schematics/boats') {
        New-Item -ItemType Directory (Join-Path $run $directory) | Out-Null
    }
    Copy-Item "$Profile/mods/buildprint-fabric-0.1.46+26.3.jar" "$run/mods"
    Copy-Item "$Profile/schematics/boats/boats-brave-quarry-x86-z23.schem" "$run/schematics/boats"
    Copy-Item "$Profile/config/buildprintvoice-catalog.tsv" "$run/config"
    Copy-Item "$Profile/options.txt" $run
    if ($Mode -eq 'Profile') {
        Get-ChildItem "$Profile/mods" -Filter '*.jar' -File |
            Where-Object { $_.Name -notmatch '^(buildprint-|fabric-api-)' } | Copy-Item -Destination "$run/mods"
        Get-ChildItem "$Profile/config" -File |
            Where-Object { $_.Name -match '^(DistantHorizons|iris|sodium|dynamic_fps|entity|ferritecore|immediatelyfast|lithium|modernfix)' } |
            Copy-Item -Destination "$run/config"
        foreach ($packDirectory in 'resourcepacks','shaderpacks') {
            if (Test-Path "$Profile/$packDirectory") { Copy-Item "$Profile/$packDirectory" "$run/$packDirectory" -Recurse }
        }
    }
    if ($DisableShaders -and (Test-Path "$run/config/iris.properties")) {
        $iris = Get-Content "$run/config/iris.properties"
        $iris -replace '^enableShaders=.*$', 'enableShaders=false' | Set-Content "$run/config/iris.properties"
    }
    $initial = Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
    if (($initial.CommitLimit - $initial.CommittedBytes) -lt 12GB) {
        throw 'Requires at least 12 GiB of Windows commit headroom to start the isolated test.'
    }
    $marker = "-Dbuildprintvoice.memoryLab=$runName"
    $launcher = Start-Process -FilePath $env:ComSpec -ArgumentList @('/d','/c',".\gradlew.bat --offline -PmemoryLabDir=$runName runClient") -PassThru -WindowStyle Hidden -RedirectStandardOutput "$run/launcher.log" -RedirectStandardError "$run/launcher-errors.log"
    Write-Host "$Mode artifacts: $run"
    $samples = [IO.StreamWriter]::new("$run/windows-memory.csv")
    $samples.AutoFlush = $true
    $samples.WriteLine('elapsed_s,phase,committed_bytes,commit_limit_bytes,available_mib,java_private_bytes,java_working_set_bytes')
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $phase = 'startup'
    $guard = $null
    $game = $null
    $checkpointTaken = $false
    $jcmd = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/jcmd.exe' }
    try {
        while (!$launcher.HasExited -and $clock.Elapsed.TotalSeconds -lt 240) {
            if (!$game) {
                $game = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
                    Where-Object { $_.CommandLine -like "*$marker*" } | Select-Object -First 1
            }
            $memory = Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
            $process = if ($game) { Get-Process -Id $game.ProcessId -ErrorAction SilentlyContinue }
            if (Test-Path "$run/logs/latest.log") {
                $event = Select-String "$run/logs/latest.log" -Pattern 'MEMORY LAB (IDLE|BOAT|SETTLE|PASSED)' | Select-Object -Last 1
                if ($event) { $phase = $event.Matches[0].Groups[1].Value.ToLowerInvariant() }
            }
            $samples.WriteLine(('{0},{1},{2},{3},{4},{5},{6}' -f [int]$clock.Elapsed.TotalSeconds,$phase,$memory.CommittedBytes,$memory.CommitLimit,$memory.AvailableMBytes,$process.PrivateMemorySize64,$process.WorkingSet64))
            $headroom = $memory.CommitLimit - $memory.CommittedBytes
            if ($headroom -lt 5GB) {
                $guard = 'Stopped at less than 5 GiB of remaining system commit.'
                break
            }
            if ($headroom -lt 7GB -and !$checkpointTaken -and $process -and $jcmd -and (Test-Path $jcmd)) {
                $checkpointTaken = $true
                Start-Process -FilePath $jcmd -ArgumentList @(
                    $process.Id, 'JFR.dump', 'filename="' + "$run/allocations-checkpoint.jfr" + '"'
                ) -WindowStyle Hidden -RedirectStandardOutput "$run/checkpoint.log" -RedirectStandardError "$run/checkpoint-errors.log"
            }
            Start-Sleep -Seconds 1
            $launcher.Refresh()
        }
        if (!$launcher.HasExited -and !$guard) { $guard = 'Stopped after 240 seconds.' }
        if ($guard) {
            if ($process) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
            Stop-Process -Id $launcher.Id -ErrorAction SilentlyContinue
            Set-Content "$run/result.txt" $guard
            throw $guard
        }
        if (!(Test-Path "$run/logs/latest.log") -or !(Select-String "$run/logs/latest.log" -Pattern 'MEMORY LAB PASSED' -Quiet) -or $launcher.ExitCode -ne 0) {
            Set-Content "$run/result.txt" 'Failed. See launcher.log and logs/latest.log.'
            throw 'The isolated test did not finish successfully. Inspect launcher and Minecraft logs.'
        }
        Set-Content "$run/result.txt" 'Passed.'
        Select-String "$run/logs/latest.log" -Pattern 'MEMORY LAB'
    } finally {
        $samples.Dispose()
    }
} finally {
    Pop-Location
}
