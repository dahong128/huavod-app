param(
    [string]$DestDir = ""
)

$ErrorActionPreference = 'Stop'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$windowsDir = Split-Path -Parent $scriptDir
$libsDir = Join-Path $windowsDir "libs"
$dllOut = Join-Path $libsDir "libmpv-2.dll"

New-Item -ItemType Directory -Force $libsDir | Out-Null

if (-not (Test-Path $dllOut)) {
    Write-Output "Fetching latest zhongfly/mpv-winbuild release metadata..."
    $headers = @{ "User-Agent" = "huavod-app-build" }
    $rel = Invoke-RestMethod -Uri "https://api.github.com/repos/zhongfly/mpv-winbuild/releases/latest" -Headers $headers -TimeoutSec 30
    $asset = $rel.assets | Where-Object { $_.name -match '^mpv-dev-x86_64-\d+.*\.7z$' } | Select-Object -First 1
    if (-not $asset) {
        $asset = $rel.assets | Where-Object { $_.name -match 'mpv-dev-x86_64' -and $_.name -notmatch 'v3' -and $_.name -match '\.7z$' } | Select-Object -First 1
    }
    if (-not $asset) {
        throw "Could not find non-v3 mpv-dev-x86_64 .7z asset in latest release."
    }

    $tmpDir = Join-Path ([System.IO.Path]::GetTempPath()) ("mpv-dev-" + [Guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Force $tmpDir | Out-Null
    $archive = Join-Path $tmpDir $asset.name
    $extractDir = Join-Path $tmpDir "extract"
    New-Item -ItemType Directory -Force $extractDir | Out-Null

    try {
        Write-Output "Downloading $($asset.name)..."
        curl.exe -sSL -o $archive $asset.browser_download_url
        if (-not (Test-Path $archive) -or (Get-Item $archive).Length -lt 1000000) {
            throw "Downloaded archive looks invalid or too small."
        }

        Write-Output "Extracting with tar.exe..."
        & tar.exe -xf $archive -C $extractDir
        if ($LASTEXITCODE -ne 0) {
            throw "tar.exe extraction failed with exit code $LASTEXITCODE"
        }

        $found = Get-ChildItem -Path $extractDir -Recurse -Filter "libmpv-2.dll" | Select-Object -First 1
        if (-not $found) {
            throw "libmpv-2.dll not found inside archive."
        }

        Copy-Item -Force $found.FullName $dllOut
        Write-Output ("Saved libmpv-2.dll to $dllOut (" + (Get-Item $dllOut).Length + " bytes)")
    }
    finally {
        if (Test-Path $tmpDir) {
            Remove-Item -Recurse -Force $tmpDir -ErrorAction SilentlyContinue
        }
    }
} else {
    Write-Output "libmpv-2.dll already exists at $dllOut"
}

if ($DestDir -ne "") {
    New-Item -ItemType Directory -Force $DestDir | Out-Null
    $destDll = Join-Path $DestDir "libmpv-2.dll"
    Copy-Item -Force $dllOut $destDll
    Write-Output "Copied libmpv-2.dll to $destDll"
}
