$ErrorActionPreference='Stop'
$base=Join-Path $PWD 'tmp\desktop'
if((Get-AuthenticodeSignature "$base\MicrosoftEdgeWebview2Setup.exe").Status -ne 'Valid'){throw 'Invalid bootstrapper'}
if((Get-FileHash "$base\nsis.7z" -Algorithm SHA512).Hash -ne '54A3228B361D98D749396A511B3E2DAE5E250FEF81BD83F68AB017A4C8A585E50FD2973DDE22A5580A0FF38DD596B6A3F181B5F42567D23F9D0A8FE1511CFDF9'){throw 'Wrong NSIS compiler archive'}
New-Item -ItemType Directory -Force release/windows | Out-Null
.\.venv\Scripts\python.exe -B desktop/bundle.py
if($LASTEXITCODE){ throw 'Candidate audit failed' }
& "$base\nsis\Bin\makensis.exe" /V2 desktop\setup.nsi > tmp/desktop/installer.log
Get-Content tmp/desktop/installer.log -Tail 12
if($LASTEXITCODE){throw 'NSIS build failed'}
$hash=(Get-FileHash release/windows/LifeLens-Setup.exe).Hash
Set-Content -Encoding ascii release/windows/SHA256SUMS.txt "$hash  LifeLens-Setup.exe"
Write-Output $hash
(Get-Item release/windows/LifeLens-Setup.exe).Length
