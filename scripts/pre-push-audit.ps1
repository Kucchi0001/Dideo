# 推送前安全审计：确保不会把密码或密钥推上 GitHub
#
# 用法：pwsh -File scripts/pre-push-audit.ps1
# 退出码 0 = 干净可以推；1 = 有问题，禁止推送
#
# 这个脚本检查六件事：
#   1. 密钥文件是否被 git 忽略
#   2. git add -A 会不会带上密钥文件
#   3. 待提交文件的**内容**里有没有真实密码
#   4. 待提交文件里有没有私钥块（PEM）
#   5. 已跟踪文件和历史提交里有没有泄露
#   6. .env / local.properties / data 这类运行时文件是否被忽略

param(
    # 凭据文件路径，存在的话用它里面的密码做内容比对
    [string]$CredentialsFile = "C:\my\keystore-credentials.txt"
)

$ErrorActionPreference = "Continue"
$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

$problems = @()
$checks = 0

function Check($name, $ok, $detail = "") {
    $script:checks++
    if ($ok) {
        Write-Host "  OK   $name" -ForegroundColor Green
    } else {
        Write-Host "  FAIL $name" -ForegroundColor Red
        if ($detail) { Write-Host "       $detail" -ForegroundColor Red }
        $script:problems += $name
    }
}

Write-Host "`n=== 1. 密钥文件是否被忽略 ===" -ForegroundColor Cyan
foreach ($p in @('android/keystore.properties', 'android/dideo-release.jks', 'android/release.jks')) {
    git check-ignore -q $p 2>$null
    Check "忽略 $p" ($LASTEXITCODE -eq 0)
}

Write-Host "`n=== 2. git add -A 会不会带上密钥 ===" -ForegroundColor Cyan
$dry = git add -A --dry-run 2>&1 | ForEach-Object { ($_ -split ' ')[-1] } | Where-Object { $_ -notmatch '^add' }
$keyInDry = $dry | Where-Object { $_ -match '\.jks$|\.keystore$|keystore\.properties$|credentials' }
Check "待提交清单（$($dry.Count) 个文件）无密钥文件" (-not $keyInDry) ($keyInDry -join ', ')

Write-Host "`n=== 3. 待提交文件的内容扫描 ===" -ForegroundColor Cyan
$realPassword = $null
if (Test-Path $CredentialsFile) {
    $m = Select-String -Path $CredentialsFile -Pattern '^存储密码\s*:\s*(.+)$'
    if ($m) { $realPassword = $m.Matches[0].Groups[1].Value.Trim() }
}

$contentHits = @()
$privateKeyHits = @()
foreach ($rel in $dry) {
    $full = Join-Path $repoRoot $rel
    if (-not (Test-Path $full) -or (Get-Item $full).PSIsContainer) { continue }
    # 只扫文本类，二进制跳过（图片、jar、apk 不可能藏明文密码）
    if ($rel -match '\.(png|jpg|jpeg|webp|ico|gif|ttf|otf|woff2?|jar|apk|aab|tar|gz|zip)$') { continue }
    $text = Get-Content $full -Raw -ErrorAction SilentlyContinue
    if (-not $text) { continue }
    if ($realPassword -and $text.Contains($realPassword)) { $contentHits += $rel }
    if ($text -match 'BEGIN (RSA |EC |OPENSSH |PGP )?PRIVATE KEY') { $privateKeyHits += $rel }
}
Check "无文件包含签名密码" (-not $contentHits) ($contentHits -join ', ')
Check "无文件包含 PEM 私钥块" (-not $privateKeyHits) ($privateKeyHits -join ', ')

Write-Host "`n=== 4. 已跟踪文件 ===" -ForegroundColor Cyan
$tracked = git ls-files 2>&1 | Where-Object { $_ -match '\.jks$|\.keystore$|keystore\.properties$' }
Check "已跟踪文件中无密钥" (-not $tracked) ($tracked -join ', ')

Write-Host "`n=== 5. 运行时文件被忽略 ===" -ForegroundColor Cyan
foreach ($p in @('.env', 'android/local.properties', 'data', '.shots', 'dist')) {
    if (Test-Path (Join-Path $repoRoot $p)) {
        git check-ignore -q $p 2>$null
        Check "忽略 $p" ($LASTEXITCODE -eq 0)
    }
}

Write-Host "`n=== 6. 提交历史 ===" -ForegroundColor Cyan
if ($realPassword) {
    $hist = git log --all -p 2>&1 | Select-String -SimpleMatch $realPassword -Quiet
    Check "历史提交中无密码泄露" (-not $hist)
} else {
    Write-Host "  SKIP 未找到凭据文件，跳过历史扫描" -ForegroundColor Yellow
}

Write-Host "`n================================" -ForegroundColor Cyan
if ($problems.Count -eq 0) {
    Write-Host "  审计通过（$checks 项检查）" -ForegroundColor Green
    Write-Host "  可以安全推送" -ForegroundColor Green
    exit 0
} else {
    Write-Host "  审计失败：$($problems.Count) 项问题" -ForegroundColor Red
    $problems | ForEach-Object { Write-Host "    - $_" -ForegroundColor Red }
    Write-Host "  ** 禁止推送 **" -ForegroundColor Red
    exit 1
}
