$ErrorActionPreference='Stop'
$installer=Get-Item release/windows/LifeLens-Setup.exe
$profile=Join-Path $env:LOCALAPPDATA 'LifeLens-Build'
$install=Join-Path $profile 'install-test'
if(Test-Path $install){throw 'The isolated installation location must be empty before testing'}
if((Get-FileHash $installer.FullName).Hash -ne (Get-Content release/windows/SHA256SUMS.txt).Split(' ')[0]){ throw 'Installer digest mismatch' }
function Invoke-LifeLensPackageTest([string]$exe,[string[]]$arguments) {
    $clock=[Diagnostics.Stopwatch]::StartNew()
    $job=Start-Process -FilePath $exe -ArgumentList $arguments -PassThru -WindowStyle Hidden
    if (-not $job.WaitForExit(300000)){throw 'Test timeout'}
    $clock.Stop()
    Write-Output "$([IO.Path]::GetFileName($exe)) exit $($job.ExitCode), $($clock.ElapsedMilliseconds) ms"
    if ($job.ExitCode){throw 'Test failed'}
}
Invoke-LifeLensPackageTest $installer.FullName @('/S','/ISOLATED')
if (-not (Test-Path "$install\app\LifeLens.exe")) {throw 'Installation missing'}
Invoke-LifeLensPackageTest "$install\app\LifeLens.exe" @('--smoke-test')
$log=(Get-ChildItem "$profile\shell-test-*\Logs\startup.log" | Sort-Object LastWriteTime -Descending | Select-Object -First 1)
Get-Content $log.FullName
$db=Join-Path $log.Directory.Parent.FullName 'Database\library.sqlite'
if (!(Test-Path $db)){throw 'Missing test profile'}
$original=(Get-FileHash $db).Hash
$env:LIFELENS_TEST_PAYLOAD="$install\app"
@"
from pathlib import Path
import json,os,hashlib
app=Path(os.environ['LIFELENS_TEST_PAYLOAD'])
manifest=json.loads(Path('tmp/desktop/payload.json').read_text())
actual={str(f.relative_to(app)) for f in app.rglob('*') if f.is_file()}
assert actual==set(manifest),(len(actual),len(manifest))
for name,sha in manifest.items():
 with (app/name).open('rb') as stream:
  assert hashlib.file_digest(stream,'sha256').hexdigest()==sha,name
print('Exact match for',len(actual),'installed files')
"@ | .\.venv\Scripts\python.exe -B -
if ($LASTEXITCODE){throw 'Installed payload mismatch'}
Invoke-LifeLensPackageTest $installer.FullName @('/S','/ISOLATED')
if ((Get-FileHash $db).Hash -ne $original){throw 'Profile changed during reinstall'}
Invoke-LifeLensPackageTest "$install\Uninstall.exe" @('/S')
for($i=0;$i -lt 120 -and (Test-Path "$install\app");$i++){Start-Sleep -Seconds 1}
if((Test-Path "$install\app") -or (Get-FileHash $db).Hash -ne $original){throw 'Uninstall check failed'}
Write-Output 'Isolated install, reinstall, removal and profile preservation passed.'

