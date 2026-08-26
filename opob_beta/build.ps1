# OPOB beta build script (ASCII-safe)
# Compatible with Android 2.3 (API 9+), pure-Java TLS
#
# ===== 签名说明（开源版）=====
# 本仓库【不包含】 pixivlite.keystore 私钥，也【不含】任何明文密码。
# 请自行准备签名密钥，并满足以下之一后构建：
#   1) 设置环境变量 OPOB_KS_PASS（keystore 与 key 的密码），例如：
#        $env:OPOB_KS_PASS = "你的密码"
#   2) 或直接编辑下方 $KS_PASS 占位符（仅本地使用，切勿提交到公开仓库）。
# 若未提供 keystore，脚本会自动生成一个调试用 keystore（仅本地自测，无法上架/更新）。

$ErrorActionPreference = "Stop"

$ROOT = Split-Path -Parent $MyInvocation.MyCommand.Path
$SDK  = "C:\AndroidSDK"
$BT   = "$SDK\build-tools\30.0.3"
$PLAT = "$SDK\platforms\android-33\android.jar"
$KS       = "$ROOT\pixivlite.keystore"   # 本地签名用，已加入 .gitignore，请勿提交
$KS_ALIAS = "pixivlite"
$KS_PASS  = if ($env:OPOB_KS_PASS) { $env:OPOB_KS_PASS } else { "CHANGE_ME_local_debug" }

Set-Location $ROOT

Write-Host "==> clean"
Remove-Item -Recurse -Force gen, obj, bin -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path gen, obj, bin | Out-Null

Write-Host "==> 1) aapt R.java"
& "$BT\aapt.exe" package -f -M AndroidManifest.xml -S res -I $PLAT -J gen -m
if ($LASTEXITCODE -ne 0) { throw "aapt R.java failed" }

Write-Host "==> 2) javac"
$srcs = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$rgen = Get-ChildItem -Path gen -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$all  = @($srcs) + @($rgen)
$libs = Get-ChildItem -Path libs -Recurse -Filter *.jar | ForEach-Object { $_.FullName }
$cp = $PLAT
if ($libs) {
    $cp = $PLAT + ";" + ($libs -join ";")
}
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$javacOut = & javac -source 1.7 -target 1.7 -encoding UTF-8 -bootclasspath $PLAT -classpath $cp -d obj $all 2>&1 | Out-String
$javacExit = $LASTEXITCODE
$ErrorActionPreference = $prevEAP
if ($javacExit -ne 0) {
    Write-Host $javacOut
    throw "javac failed"
}

Write-Host "==> 3) jar + d8"
Push-Location obj
& jar cf "$ROOT\bin\classes.jar" -C . .
Pop-Location
$libJars = Get-ChildItem -Path libs -Filter *.jar | ForEach-Object { $_.FullName }
$d8Args = @("--output", "$ROOT\bin\classes-dex.zip", "--lib", $PLAT, "--min-api", "9", "$ROOT\bin\classes.jar")
if ($libJars) {
    $d8Args += $libJars
}
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& java -cp "$BT\lib\d8.jar" com.android.tools.r8.D8 $d8Args > $null 2>&1
$d8Exit = $LASTEXITCODE
$ErrorActionPreference = $prevEAP
if ($d8Exit -ne 0) { throw "d8 failed" }
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::ExtractToDirectory("$ROOT\bin\classes-dex.zip", "$ROOT\bin\dex_extract")
# 处理 multidex：SpongyCastle 体积较大，d8 会产出 classes.dex / classes2.dex ...，需全部移出
Get-ChildItem "$ROOT\bin\dex_extract\classes*.dex" | ForEach-Object {
    Move-Item $_.FullName "$ROOT\bin\$($_.Name)" -Force
}
Remove-Item -Recurse -Force "$ROOT\bin\classes-dex.zip", "$ROOT\bin\dex_extract"

Write-Host "==> 4) aapt package"
& "$BT\aapt.exe" package -f -M AndroidManifest.xml -S res -I $PLAT -F "$ROOT\bin\app.unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw "aapt package failed" }

Write-Host "==> 5) aapt add dex (multidex aware)"
Push-Location "$ROOT\bin"
Get-ChildItem "$ROOT\bin\classes*.dex" | ForEach-Object {
    & "$BT\aapt.exe" add app.unsigned.apk $_.Name | Out-Null
}
Pop-Location

# OPOB beta：不再打包 Conscrypt native .so，SpongyCastle 纯 Java TLS 全 ABI 通用。

if (-not (Test-Path $KS)) {
    Write-Host "==> generate keystore (debug, password from `$KS_PASS)"
    $ktArgs = @("-genkeypair","-keystore",$KS,"-storetype","JKS","-storepass",$KS_PASS,
        "-alias",$KS_ALIAS,"-keypass",$KS_PASS,"-keyalg","RSA","-keysize","2048","-validity","20000",
        "-dname","CN=OldPixOpen,O=OldPixOpen,C=CN")
    $p = Start-Process -FilePath "keytool" -ArgumentList $ktArgs -NoNewWindow -Wait -PassThru `
        -RedirectStandardOutput "$ROOT\kt_out.txt" -RedirectStandardError "$ROOT\kt_err.txt"
    if ($p.ExitCode -ne 0 -or -not (Test-Path $KS)) {
        Write-Host (Get-Content "$ROOT\kt_err.txt" -Raw)
        throw "keystore generation failed"
    }
    Remove-Item "$ROOT\kt_out.txt","$ROOT\kt_err.txt" -ErrorAction SilentlyContinue
}

Write-Host "==> 6) zipalign"
& "$BT\zipalign.exe" -f -v 4 "$ROOT\bin\app.unsigned.apk" "$ROOT\bin\app.aligned.apk" 2>&1 | Select-Object -Last 1

Write-Host "==> 7) apksigner"
& "$BT\apksigner.bat" sign --v1-signing-enabled true --v2-signing-enabled true `
    --ks $KS --ks-pass "pass:$KS_PASS" --ks-key-alias $KS_ALIAS --key-pass "pass:$KS_PASS" `
    --out "$ROOT\bin\OPOB_beta.apk" "$ROOT\bin\app.aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Write-Host ""
Write-Host "BUILD OK: $ROOT\bin\OPOB_beta.apk"
$size = (Get-Item "$ROOT\bin\OPOB_beta.apk").Length
Write-Host ("Size: {0:N0} bytes ({1:N2} KB)" -f $size, ($size/1024))
