[CmdletBinding()]
param(
    [string]$Tag = "v1.0.0-beta",
    [string]$Title = "LifeLens AI v1.0.0 — Android Beta",
    [switch]$PublishImmediately
)

$ErrorActionPreference = "Stop"

$projectRoot = Split-Path -Parent $PSScriptRoot
$releaseDir = Join-Path $projectRoot "release\android"
$notesPath = Join-Path $releaseDir "RELEASE-NOTES.md"
$assets = @(
    (Join-Path $releaseDir "LifeLens-AI-1.0.0-beta.apk"),
    (Join-Path $releaseDir "LifeLens-AI-1.0.0-text-model-e5-small-int8.zip"),
    (Join-Path $releaseDir "LifeLens-AI-1.0.0-visual-model-clip-vit-b32-fp16.zip"),
    (Join-Path $releaseDir "SHA256SUMS.txt"),
    (Join-Path $releaseDir "INSTALLATION-GUIDE.md"),
    (Join-Path $releaseDir "RELEASE-NOTES.md")
)

foreach ($a in $assets) {
    if (-not (Test-Path -LiteralPath $a -PathType Leaf)) {
        throw "Missing release asset: $a"
    }
}

$secToken = Read-Host "Enter GitHub Personal Access Token with repo scope (input hidden)" -AsSecureString
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($secToken)
try {
    $token = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
} finally {
    [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
}

$headers = @{
    Authorization = "Bearer $token"
    Accept        = "application/vnd.github+json"
    "User-Agent"  = "LifeLens-Release-Script"
}

try {
    $body = @{
        tag_name         = $Tag
        target_commitish = "main"
        name             = $Title
        body             = (Get-Content -LiteralPath $notesPath -Raw -Encoding UTF8)
        draft            = (-not $PublishImmediately)
        prerelease       = $true
    } | ConvertTo-Json -Depth 4

    Write-Host "Creating GitHub release ($Tag, draft=$(-not $PublishImmediately), prerelease=true)..."
    $rel = Invoke-RestMethod -Method Post -Uri "https://api.github.com/repos/VaasuDhawale/LifeLens/releases" -Headers $headers -Body $body -ContentType "application/json"
    $uploadBase = $rel.upload_url -replace '\{\?name,label\}$', ''

    foreach ($assetPath in $assets) {
        $name = [System.IO.Path]::GetFileName($assetPath)
        $contentType = if ($name.EndsWith(".apk")) {
            "application/vnd.android.package-archive"
        } elseif ($name.EndsWith(".zip")) {
            "application/zip"
        } else {
            "text/plain"
        }
        $uri = "$uploadBase`?name=$([Uri]::EscapeDataString($name))"
        Write-Host "Uploading $name..."
        Invoke-RestMethod -Method Post -Uri $uri -Headers $headers -InFile $assetPath -ContentType $contentType | Out-Null
    }

    Write-Host "Release created successfully: $($rel.html_url)"
} finally {
    $token = $null
}
