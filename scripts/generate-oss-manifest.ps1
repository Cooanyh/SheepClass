param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [Parameter(Mandatory = $true)][string]$VersionName,
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [string]$Changelog = "绵羊课堂常规更新与体验优化。",
    [string]$BaseUrl = "https://static.coren.xin",
    [string]$ObjectPrefix = "software/update/sheepclass",
    [bool]$ForceInstall = $false,
    [int]$ForceInstallLessVersion = 0,
    [string]$OutputPath = "stackbricks_manifest.json"
)

if (-not (Test-Path $ApkPath)) {
    Write-Error "APK file not found: $ApkPath"
    exit 1
}

$fileItem = Get-Item $ApkPath
$sha256 = (Get-FileHash -Path $fileItem.FullName -Algorithm SHA256).Hash.ToLower()
$sizeBytes = $fileItem.Length
$apkFileName = "SheepClass-$VersionName.apk"
$objectKey = "$($ObjectPrefix.TrimEnd('/'))/$apkFileName"
$releaseDate = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()

$entry = [ordered]@{
    packageName             = "com.sheepclass.app"
    versionCode             = $VersionCode
    versionName             = $VersionName
    releaseDate             = $releaseDate
    changelog               = $Changelog
    forceInstall            = $ForceInstall
    forceInstallLessVersion = $ForceInstallLessVersion
    possibleDownloadPath    = @(
        [ordered]@{
            authority             = "org.aquamarine5.brainspark.stackbricks.downloadpath.cloudflare"
            filename              = $apkFileName
            additionalInformation = [ordered]@{
                baseUrl   = $BaseUrl.TrimEnd('/')
                objectKey = $objectKey
                sha256    = $sha256
                sizeBytes = $sizeBytes
            }
        }
    )
}

$manifest = [ordered]@{
    manifestVersion = 4
    latestStable    = $entry
    latestTest      = $entry
}

$jsonText = $manifest | ConvertTo-Json -Depth 10
[System.IO.File]::WriteAllText((Join-Path (Get-Location) $OutputPath), $jsonText, [System.Text.UTF8Encoding]::new($false))

Write-Host "Generated $OutputPath"
Write-Host "  APK filename : $apkFileName"
Write-Host "  Object key   : $objectKey"
Write-Host "  SHA-256      : $sha256"
Write-Host "  Size bytes   : $sizeBytes"
