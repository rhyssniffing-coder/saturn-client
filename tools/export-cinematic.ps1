[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Video,

    [string]$GameDir = "$env:APPDATA\.minecraft",
    [string]$Pack = 'bus_stop',
    [int]$Fps = 60,
    [int]$Width = 0,
    [int]$Height = 0,

    [switch]$BusClip,
    [double]$BusStart = 0,
    [double]$BusEnd = 0,

    [switch]$BakedPreview,
    [int]$LoopSeconds = 0,

    [string]$Music
)

$ErrorActionPreference = 'Stop'

if ($Pack -match '[\\/]|^\.\.$') {
    throw 'Pack must be a folder name, not a path.'
}
if (-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)) {
    throw 'ffmpeg is required. Install it and make sure it is on PATH.'
}
if (-not (Test-Path -LiteralPath $Video)) {
    throw "Video not found: $Video"
}

$Video = (Resolve-Path -LiteralPath $Video).Path
$cinematic = Join-Path $GameDir 'Saturn Client/cinematic'
$packDir = Join-Path $cinematic $Pack
$frames = Join-Path $packDir 'frames'
$busFrames = Join-Path $packDir 'bus_frames'
New-Item -ItemType Directory -Force -Path $frames | Out-Null
New-Item -ItemType Directory -Force -Path $busFrames | Out-Null

$filter = if ($Width -gt 0 -and $Height -gt 0) {
    'fps={0},scale={1}:{2}:force_original_aspect_ratio=increase,crop={1}:{2}' -f $Fps, $Width, $Height
} else {
    'fps={0}' -f $Fps
}

if ($BakedPreview) {
    Write-Host "Exporting baked preview frames to $frames"
    if ($LoopSeconds -gt 0) {
        & ffmpeg -y -stream_loop 20 -i $Video -t $LoopSeconds -vf $filter -start_number 0 -q:v 5 (Join-Path $frames 'frame_%06d.jpg')
    } else {
        & ffmpeg -y -i $Video -vf $filter -start_number 0 -q:v 5 (Join-Path $frames 'frame_%06d.jpg')
    }
    if ($LASTEXITCODE -ne 0) { throw 'ffmpeg failed while exporting preview frames.' }
    Set-Content -LiteralPath (Join-Path $packDir 'preview.txt') -Value "Baked bus preview; $LoopSeconds second loop; skip the separate overlay."
} else {
    Write-Host "Exporting ambient frames to $frames"
    & ffmpeg -y -i $Video -vf $filter -start_number 0 (Join-Path $frames 'frame_%06d.png')
    if ($LASTEXITCODE -ne 0) { throw 'ffmpeg failed while exporting ambient frames.' }

    if ($BusClip -and $BusEnd -gt $BusStart) {
        $duration = $BusEnd - $BusStart
        Write-Host "Exporting bus frames to $busFrames"
        & ffmpeg -y -ss $BusStart -t $duration -i $Video -vf $filter -start_number 0 (Join-Path $busFrames 'frame_%06d.png')
        if ($LASTEXITCODE -ne 0) { throw 'ffmpeg failed while exporting bus frames.' }
    }
}

$videoDir = Split-Path -Parent $Video
$defaultMusic = Join-Path $videoDir 'Anime Thighs.mp3'
if (-not (Test-Path -LiteralPath $defaultMusic)) { $defaultMusic = Join-Path $videoDir 'Pillow.mp3' }
$musicSource = if ($Music) { $Music } else { $defaultMusic }
if (Test-Path -LiteralPath $musicSource) {
    $musicName = Split-Path -Leaf $musicSource
    Copy-Item -LiteralPath $musicSource -Destination (Join-Path $packDir $musicName) -Force
    Write-Host "Copied soundtrack to $(Join-Path $packDir $musicName)"
} else {
    Write-Host 'No Anime Thighs.mp3 or Pillow.mp3 found; the menu will use procedural rain and thunder only.'
}

Write-Host "Done. Select frame pack '$Pack' in the CinematicMenu module."
