param([Parameter(Mandatory)][string]$Directory)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path $Directory).Path
$speaker = New-Object -ComObject SAPI.SpVoice
$format = New-Object -ComObject SAPI.SpAudioFormat
$format.Type = 18
Get-Content -LiteralPath (Join-Path $root 'phrases.tsv') | ForEach-Object {
    $id, $file, $alias, $phrase = $_ -split "`t", 4
    $stream = New-Object -ComObject SAPI.SpFileStream
    $stream.Format = $format
    $stream.Open((Join-Path $root "$id.wav"), 3, $false)
    try {
        $speaker.AudioOutputStream = $stream
        [void]$speaker.Speak("$phrase.")
    } finally {
        $stream.Close()
    }
}
