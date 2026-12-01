# 生成 M2/M3 用的真实测试视频。
# 覆盖 9:16 / 3:4 / 1:1 / 4:3 / 16:9 五种比例，以及 mp4/mkv/avi/mov 四种容器，
# 让后端的 playable 判定与卡片的 contain 行为都有真实样本。
#
# 用法（在 frontend 目录下）：pwsh -File scripts/make-samples.ps1

$ErrorActionPreference = 'Stop'
$ff = 'C:\ffmpeg\bin\ffmpeg.exe'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..') | Select-Object -ExpandProperty Path
$out = Join-Path $root 'videos'

# dir, name, w, h, c0, c1, seconds, container
$specs = @(
  @('daily',  'morning-river',      540,  960, '0x16283a', '0xd9a14a',  8, 'mp4'),
  @('daily',  'kitchen-3pm',        720,  960, '0x3a2418', '0xe8c07a',  6, 'mp4'),
  @('daily',  'white-sheets',       540,  960, '0x2a2a30', '0xb8bcc4',  5, 'mp4'),
  @('daily',  'moving-day',         720,  960, '0x2f1f2a', '0xc4785e',  9, 'mp4'),
  @('daily',  'spring-festival',    540,  960, '0x3a1414', '0xf0b34a',  7, 'mp4'),
  @('daily',  'room-light',         540,  960, '0x1e1a26', '0xd6b98a', 11, 'mp4'),

  @('night',  'convenience-store', 1280,  720, '0x0d1a2e', '0x4a8fd6', 10, 'mp4'),
  @('night',  'neon-rain',         1280,  720, '0x20102e', '0xd44a8a', 12, 'mp4'),
  @('night',  'last-train',        1280,  720, '0x101c22', '0x6ec8c0',  9, 'mp4'),
  @('night',  'closing-time',       960,  720, '0x1a1410', '0xa8702a', 14, 'mkv'),
  @('night',  'street-dog',         540,  960, '0x141a14', '0x8aa05a',  6, 'mp4'),
  @('night',  'late-diner',         540,  960, '0x241408', '0xe09a3a',  8, 'mp4'),

  @('travel', 'coastal-road',      1280,  720, '0x0f2028', '0x5ec0a8', 13, 'mp4'),
  @('travel', 'third-tunnel',      1280,  720, '0x1c1c24', '0x9a9aa8', 11, 'mov'),
  @('travel', 'summer-sea-breeze',  720,  960, '0x0c2436', '0x54b8d8', 10, 'mp4'),
  @('travel', 'harbor',             960,  720, '0x1a2028', '0xc0a06a', 9, 'mov'),
  @('travel', 'mountain-climb',     720,  960, '0x142014', '0x7aa860', 15, 'mp4'),
  @('travel', 'riverbank',          540,  960, '0x1e2416', '0xb0b060',  7, 'mp4'),

  @('clips',  'cat-alley',          540,  960, '0x201a14', '0xd0a070',  5, 'mp4'),
  @('clips',  'first-snow',         720,  720, '0x1c2028', '0xdae6f0',  6, 'mp4'),
  @('clips',  'streetlight',       1280,  720, '0x101418', '0x88a0c0',  8, 'mp4'),
  @('clips',  'ten-min-to-sunset', 1280,  720, '0x2a1608', '0xf07830', 12, 'mp4'),
  @('clips',  'old-film',           960,  720, '0x2a2018', '0x9a7a4a', 10, 'avi'),
  @('clips',  'highway-hour',      1280,  720, '0x141a20', '0x7088a0', 16, 'mp4')
)

$made = 0
foreach ($s in $specs) {
  $dir = Join-Path $out $s[0]
  if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
  $file = Join-Path $dir ("{0}.{1}" -f $s[1], $s[7])
  if (Test-Path $file) { continue }

  $size = "{0}x{1}" -f $s[2], $s[3]
  $src = "gradients=s=${size}:c0=$($s[4]):c1=$($s[5]):x0=0:y0=0:x1=$($s[2]):y1=$($s[3]):speed=0.014"
  $audio = "sine=frequency=196:sample_rate=44100"

  switch ($s[7]) {
    'mkv' {
      & $ff -loglevel error -y -f lavfi -i $src -f lavfi -i $audio -t $s[6] `
        -vf 'format=yuv420p,vignette=PI/5' -c:v libx264 -preset veryfast -crf 30 `
        -c:a aac -b:a 64k -shortest $file
    }
    'avi' {
      & $ff -loglevel error -y -f lavfi -i $src -f lavfi -i $audio -t $s[6] `
        -vf 'format=yuv420p,vignette=PI/5' -c:v mpeg4 -qscale:v 8 `
        -c:a libmp3lame -b:a 64k -shortest $file
    }
    default {
      & $ff -loglevel error -y -f lavfi -i $src -f lavfi -i $audio -t $s[6] `
        -vf 'format=yuv420p,vignette=PI/5' -c:v libx264 -preset veryfast -crf 30 `
        -c:a aac -b:a 64k -shortest -movflags +faststart $file
    }
  }
  $made++
  Write-Host ("  {0,-22} {1,5} {2}" -f $s[1], $s[7], $size)
}

# 一个 hevc 样本：用来验证「浏览器不可播 → 需转换」的真实路径
$hevc = Join-Path $out 'travel\tunnel-hevc.mov'
if (-not (Test-Path $hevc)) {
  & $ff -loglevel error -y -f lavfi -i 'gradients=s=1280x720:c0=0x1a1a22:c1=0x8a8a9a:speed=0.01' `
    -f lavfi -i 'sine=frequency=196:sample_rate=44100' -t 9 `
    -vf 'format=yuv420p' -c:v libx265 -preset ultrafast -crf 32 -tag:v hvc1 `
    -c:a aac -b:a 64k -shortest $hevc 2>$null
  if (Test-Path $hevc) { Write-Host "  tunnel-hevc            hevc  1280x720" }
}

$total = (Get-ChildItem $out -Recurse -File | Measure-Object Length -Sum)
Write-Host ("`n生成 {0} 个文件，合计 {1:N1} MB" -f $total.Count, ($total.Sum / 1MB))
