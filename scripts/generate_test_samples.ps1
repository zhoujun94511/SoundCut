param(
    [string]$OutDir = (Join-Path (Split-Path -Parent $PSScriptRoot) "app\src\androidTest\assets")
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Run-Ffmpeg([string[]]$ArgsList) {
    & ffmpeg -y -hide_banner -loglevel error @ArgsList
    if ($LASTEXITCODE -ne 0) {
        throw "ffmpeg failed: $($ArgsList -join ' ')"
    }
}

Write-Host "Generating reproducible test media samples in $OutDir ..."

# 1. MP4 + AAC stereo 48kHz (Left 440Hz, Right 880Hz, 3.0s) - tests M4A direct remux & MP3 stereo 192kbps
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=blue:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=3",
    "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=3",
    "-filter_complex", "[1:a][2:a]amerge=inputs=2[a]",
    "-map", "0:v", "-map", "[a]",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "48000",
    "$OutDir\sample_aac_stereo.mp4"
)

# 2. WebM + Opus stereo 48kHz (Left 440Hz, Right 880Hz, 3.0s) - tests non-AAC M4A transcode & MP3 stereo
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=green:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=3",
    "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=3",
    "-filter_complex", "[1:a][2:a]amerge=inputs=2[a]",
    "-map", "0:v", "-map", "[a]",
    "-c:v", "libvpx", "-b:v", "200k",
    "-c:a", "libopus", "-b:a", "96k", "-ac", "2", "-ar", "48000",
    "$OutDir\sample_opus_stereo.webm"
)

# 3. MKV + Vorbis mono 44.1kHz (660Hz, 3.0s) - tests mono M4A transcode & MP3 mono 96kbps
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=orange:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", "sine=frequency=660:sample_rate=44100:duration=3",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "libvorbis", "-q:a", "4", "-ac", "1", "-ar", "44100",
    "$OutDir\sample_vorbis_mono.mkv"
)

# 4. MOV + AAC stereo 44.1kHz (2.0s) - tests MOV container support
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=purple:s=320x240:r=24:d=2",
    "-f", "lavfi", "-i", "sine=frequency=523:sample_rate=44100:duration=2",
    "-f", "lavfi", "-i", "sine=frequency=659:sample_rate=44100:duration=2",
    "-filter_complex", "[1:a][2:a]amerge=inputs=2[a]",
    "-map", "0:v", "-map", "[a]",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "44100",
    "$OutDir\sample_mov_aac.mov"
)

# 5. MP4 without audio track (2.0s) - tests NO_AUDIO_TRACK error
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=red:s=320x240:r=24:d=2",
    "-an", "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "$OutDir\sample_no_audio.mp4"
)

# 6. MP4 with silent AAC track (2.0s) - tests silent track extraction succeeds
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=gray:s=320x240:r=24:d=2",
    "-f", "lavfi", "-i", "anullsrc=channel_layout=stereo:sample_rate=44100",
    "-t", "2",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k",
    "$OutDir\sample_silent.mp4"
)

# 7. MP4 with two audio tracks (track 1 eng 440Hz, track 2 zho 880Hz, 3.0s)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=teal:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=3",
    "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=3",
    "-map", "0:v", "-map", "1:a", "-map", "2:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k",
    "-metadata:s:a:0", "language=eng",
    "-metadata:s:a:1", "language=zho",
    "$OutDir\sample_multitrack.mp4"
)

# 8. Very short AAC audio (0.35s) - tests short track EOS & MP3 flush
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=yellow:s=320x240:r=24:d=0.35",
    "-f", "lavfi", "-i", "sine=frequency=1000:sample_rate=44100:duration=0.35",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k", "-ac", "1", "-ar", "44100",
    "$OutDir\sample_short.mp4"
)

# 9. Non-zero start PTS (offset audio by +1.5s, 2.5s duration)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=navy:s=320x240:r=24:d=2.5",
    "-itsoffset", "1.5",
    "-f", "lavfi", "-i", "sine=frequency=500:sample_rate=48000:duration=2.5",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "48000",
    "$OutDir\sample_nonzero_start.mp4"
)

# 10. Longer video (30s) for bounded-memory & cancellation testing
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=darkgreen:s=320x240:r=24:d=30",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=30",
    "-f", "lavfi", "-i", "sine=frequency=660:sample_rate=44100:duration=30",
    "-filter_complex", "[1:a][2:a]amerge=inputs=2[a]",
    "-map", "0:v", "-map", "[a]",
    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "44100",
    "$OutDir\sample_large_30s.mp4"
)

# 12. Head/tail markers: 0-0.5s 300Hz, 0.5-2.5s 700Hz, 2.5-3.0s 1500Hz. Left/right stereo markers.
$marker = "aevalsrc='0.5*sin(2*PI*if(lt(t,0.5),300,if(lt(t,2.5),700,1500))*t)|0.5*sin(2*PI*if(lt(t,0.5),450,if(lt(t,2.5),1000,2200))*t)':s=48000:d=3"
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=maroon:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", $marker,
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "aac", "-b:a", "192k", "-ac", "2", "-ar", "48000",
    "$OutDir\sample_markers_aac.mp4"
)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=maroon:s=320x240:r=24:d=3",
    "-f", "lavfi", "-i", $marker,
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libvpx", "-b:v", "200k",
    "-c:a", "libopus", "-b:a", "128k", "-ac", "2", "-ar", "48000",
    "$OutDir\sample_markers_opus.webm"
)

# 13. Short non-AAC track (0.35s Opus) for transcode EOS
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=olive:s=320x240:r=24:d=0.35",
    "-f", "lavfi", "-i", "sine=frequency=1000:sample_rate=48000:duration=0.35",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libvpx", "-b:v", "200k",
    "-c:a", "libopus", "-b:a", "96k", "-ac", "1", "-ar", "48000",
    "$OutDir\sample_short_opus.webm"
)

# 14. 5.1 multichannel Opus (tests ITU-R BS.775 5.1 -> 2.0 stereo downmix for M4A & MP3)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=silver:s=320x240:r=24:d=2",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libvpx", "-b:v", "200k",
    "-c:a", "libopus", "-b:a", "256k", "-ac", "6", "-ar", "48000",
    "$OutDir\sample_surround_opus.webm"
)

# 16. Hi-Res 96kHz stereo FLAC in MKV (Left 440Hz, Right 880Hz, 2.0s - tests 96kHz -> 48kHz anti-aliased resampling)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=cyan:s=320x240:r=24:d=2",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=96000:duration=2",
    "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=96000:duration=2",
    "-filter_complex", "[1:a][2:a]amerge=inputs=2[a]",
    "-map", "0:v", "-map", "[a]",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "flac", "-ac", "2", "-ar", "96000",
    "$OutDir\sample_hires_96k.mkv"
)

# 17. 10-channel Opus in MKV (>8ch boundary -> must fail explicitly with UNSUPPORTED_AUDIO_FORMAT)
Run-Ffmpeg @(
    "-f", "lavfi", "-i", "color=c=black:s=320x240:r=24:d=1.5",
    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=1.5",
    "-map", "0:v", "-map", "1:a",
    "-c:v", "libx264", "-pix_fmt", "yuv420p",
    "-c:a", "libopus", "-mapping_family", "255", "-b:a", "320k", "-ac", "10", "-ar", "48000",
    "$OutDir\sample_10ch_unsupported.mkv"
)

# 15. Encrypted (CENC) MP4
Run-Ffmpeg @(
    "-i", "$OutDir\sample_aac_stereo.mp4", "-c", "copy",
    "-encryption_scheme", "cenc-aes-ctr",
    "-encryption_key", "00112233445566778899aabbccddeeff",
    "-encryption_kid", "ffeeddccbbaa99887766554433221100",
    "$OutDir\sample_encrypted.mp4"
)

# 11. Corrupt file (invalid bytes)
[System.IO.File]::WriteAllBytes("$OutDir\sample_corrupt.mp4", [byte[]](0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0xFF, 0xFE, 0xFD, 0xFC, 0x01, 0x02, 0x03))

Write-Host "All test samples generated successfully:"
Get-ChildItem $OutDir | Format-Table Name, Length -AutoSize
