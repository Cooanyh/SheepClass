param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [Parameter(Mandatory = $true)][string]$VersionName,
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [string]$Changelog = "绵羊课堂正式版发布与体验优化。",
    [string]$BaseUrl = "https://static.coren.xin",
    [string]$ObjectPrefix = "software/update/sheepclass",
    [bool]$ForceInstall = $false,
    [int]$ForceInstallLessVersion = 0,
    [string]$ManifestPath = "stackbricks_manifest.json"
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $ApkPath)) {
    throw "APK file not found: $ApkPath"
}

$ak = $env:OSS_ACCESS_KEY_ID
$sk = $env:OSS_ACCESS_KEY_SECRET
$bucket = $env:OSS_BUCKET
$region = $env:OSS_REGION
if ([string]::IsNullOrWhiteSpace($ak) -or [string]::IsNullOrWhiteSpace($sk) -or [string]::IsNullOrWhiteSpace($bucket) -or [string]::IsNullOrWhiteSpace($region)) {
    throw "Missing OSS_ACCESS_KEY_ID / OSS_ACCESS_KEY_SECRET / OSS_BUCKET / OSS_REGION environment variables."
}

$genScript = Join-Path $PSScriptRoot "generate-oss-manifest.ps1"
& $genScript `
    -ApkPath $ApkPath `
    -VersionName $VersionName `
    -VersionCode $VersionCode `
    -Changelog $Changelog `
    -BaseUrl $BaseUrl `
    -ObjectPrefix $ObjectPrefix `
    -ForceInstall $ForceInstall `
    -ForceInstallLessVersion $ForceInstallLessVersion `
    -OutputPath $ManifestPath
if ($LASTEXITCODE -ne 0) { throw "Manifest generation failed." }

$apkFileName = "SheepClass-$VersionName.apk"
$prefixClean = $ObjectPrefix.Trim('/')
$apkObjectKey = "$prefixClean/$apkFileName"
$manifestObjectKey = "$prefixClean/stackbricks_manifest.json"

$pyScript = @'
import base64
import email.utils
import hashlib
import hmac
import os
import sys
import urllib.request

ak = os.environ["OSS_ACCESS_KEY_ID"]
sk = os.environ["OSS_ACCESS_KEY_SECRET"]
bucket = os.environ["OSS_BUCKET"]
region = os.environ["OSS_REGION"]
endpoint = f"https://{bucket}.{region}.aliyuncs.com"

def put_object(local_path: str, object_key: str, content_type: str, cache_control: str):
    with open(local_path, "rb") as f:
        data = f.read()
    date_hdr = email.utils.formatdate(usegmt=True)
    resource = f"/{bucket}/{object_key}"
    string_to_sign = f"PUT\n\n{content_type}\n{date_hdr}\n{resource}"
    sig = base64.b64encode(
        hmac.new(sk.encode("utf-8"), string_to_sign.encode("utf-8"), hashlib.sha1).digest()
    ).decode("utf-8")
    url = f"{endpoint}/{object_key}"
    req = urllib.request.Request(url, data=data, method="PUT")
    req.add_header("Date", date_hdr)
    req.add_header("Content-Type", content_type)
    req.add_header("Cache-Control", cache_control)
    req.add_header("Authorization", f"OSS {ak}:{sig}")
    with urllib.request.urlopen(req, timeout=180) as resp:
        if resp.status not in (200, 201):
            raise RuntimeError(f"OSS upload failed for {object_key}: HTTP {resp.status}")
    print(f"Uploaded {object_key} ({len(data)} bytes) -> HTTP {resp.status}")

apk_path, apk_key, manifest_path, manifest_key = sys.argv[1:5]
put_object(apk_path, apk_key, "application/vnd.android.package-archive", "public, max-age=31536000")
put_object(manifest_path, manifest_key, "application/json; charset=utf-8", "no-cache, no-store, must-revalidate")
'@

$tmpPy = [System.IO.Path]::GetTempFileName() + ".py"
try {
    [System.IO.File]::WriteAllText($tmpPy, $pyScript, [System.Text.UTF8Encoding]::new($false))
    & python $tmpPy (Resolve-Path $ApkPath).Path $apkObjectKey (Resolve-Path $ManifestPath).Path $manifestObjectKey
    if ($LASTEXITCODE -ne 0) { throw "OSS upload script failed." }
} finally {
    Remove-Item $tmpPy -ErrorAction SilentlyContinue
}

$cdnBase = $BaseUrl.TrimEnd('/')
$manifestUrl = "$cdnBase/$manifestObjectKey`?t=$([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds())"
$apkUrl = "$cdnBase/$apkObjectKey"

Write-Host "Verifying CDN endpoints..."
$manifestResp = Invoke-RestMethod -Uri $manifestUrl -Method Get -TimeoutSec 30 -UseBasicParsing
if ($manifestResp.latestStable.versionName -ne $VersionName -or $manifestResp.latestStable.versionCode -ne $VersionCode) {
    throw "CDN manifest mismatch: got $($manifestResp.latestStable.versionName) ($($manifestResp.latestStable.versionCode))"
}
$headResp = Invoke-WebRequest -Uri $apkUrl -Method Head -TimeoutSec 30 -UseBasicParsing
if ($headResp.StatusCode -ne 200) {
    throw "CDN APK HEAD check failed: $($headResp.StatusCode)"
}
Write-Host "OSS Release Verified:"
Write-Host "  Manifest URL : $cdnBase/$manifestObjectKey"
Write-Host "  APK URL      : $apkUrl"
Write-Host "  Content-Len  : $($headResp.Headers['Content-Length'])"
