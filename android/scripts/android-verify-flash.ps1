# Android 切条闪现检测：只负责抓图，判断交给人眼看。
#
# 之前尝试用像素亮度自动判定，但截图路径与 System.Drawing 在 pwsh 7 下
# 都不可靠。抓图这件事本身不值得再写一套图像分析。

$ErrorActionPreference = "Continue"
$adb = "C:\Android\sdk\platform-tools\adb.exe"
$pkg = "io.github.kucchi0001.dideo.debug"
$shots = Join-Path $PSScriptRoot "..\..\.shots"

if (-not (Test-Path $shots)) { New-Item -ItemType Directory -Path $shots -Force | Out-Null }

function Grab([string]$name) {
    & $adb shell screencap -p /sdcard/_t.png 2>&1 | Out-Null
    $dest = Join-Path $shots $name
    & $adb pull /sdcard/_t.png $dest 2>&1 | Out-Null
    Write-Host ("  已保存 " + $name)
}

Write-Host "=========== 启动 ===========" -ForegroundColor Cyan
& $adb shell am force-stop $pkg 2>&1 | Out-Null
& $adb shell am start -n "$pkg/io.github.kucchi0001.dideo.MainActivity" 2>&1 | Out-Null
Start-Sleep -Seconds 9

Write-Host "`n=========== 1. 静置（UI 应隐藏）===========" -ForegroundColor Cyan
Start-Sleep -Seconds 3
Grab "ad-1-idle.png"

Write-Host "`n=========== 2. 切条过程中连拍 ===========" -ForegroundColor Cyan
& $adb shell input swipe 540 1700 540 700 120 2>&1 | Out-Null
Start-Sleep -Milliseconds 150
Grab "ad-2-switching.png"
Start-Sleep -Milliseconds 500
Grab "ad-3-after-switch.png"

Write-Host "`n=========== 3. 再切一条 ===========" -ForegroundColor Cyan
& $adb shell input swipe 540 1700 540 700 120 2>&1 | Out-Null
Start-Sleep -Seconds 1
Grab "ad-4-next.png"

Write-Host "`n=========== 4. 点按（UI 应出现）===========" -ForegroundColor Cyan
& $adb shell input tap 540 1200 2>&1 | Out-Null
Start-Sleep -Milliseconds 900
Grab "ad-5-tapped.png"

Write-Host "`n=========== 5. 暂停后应常驻 ===========" -ForegroundColor Cyan
Start-Sleep -Seconds 3
Grab "ad-6-paused.png"

Write-Host "`n完成。看图判断：" -ForegroundColor Cyan
Write-Host "  ad-1-idle       播放中，底部应完全没有进度条/标题"
Write-Host "  ad-2/3/4        切条过程中，底部同样应干净"
Write-Host "  ad-5-tapped     点按后，底部应出现完整叠层"
Write-Host "  ad-6-paused     3 秒后仍在，说明暂停态常驻"
