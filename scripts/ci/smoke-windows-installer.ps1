# Run only on a fresh hosted Windows runner, never on a developer machine.
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or !$IsWindows) {
    throw 'The installer smoke test requires a hosted Windows runner.'
}
$installer = @(Get-ChildItem installer -Recurse -Filter *.msi)
$plugin = @(Get-ChildItem plugin -Filter curl-*.jar)
if ($installer.Count -ne 1 -or $plugin.Count -ne 1) {
    throw 'Expected one MSI and one curl plugin.'
}
$python = (Get-Command python.exe).Source
$launcher = Join-Path $env:ProgramFiles 'habiTv\habiTv.exe'
if (Test-Path $launcher) { throw 'Unexpected pre-existing installation.' }
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
$env:JAVA_HOME = $null
$env:JDK_HOME = $null
if (Get-Command java.exe -ErrorAction SilentlyContinue) { throw 'External java found.' }
$install = Start-Process msiexec.exe -ArgumentList @('/i', ('"' + $installer[0].FullName + '"'), '/qn', '/norestart') -WindowStyle Hidden -Wait -PassThru
if ($install.ExitCode -ne 0 -or !(Test-Path $launcher)) {
    throw "Installation failed with code $($install.ExitCode)"
}
Get-FileHash $installer[0].FullName
$runtime = Join-Path (Split-Path $launcher) 'runtime'
Get-Content (Join-Path $runtime 'release') | Select-String '^JAVA_VERSION='
$homeDir = Join-Path $env:RUNNER_TEMP 'gui-profile'
New-Item -ItemType Directory -Path "$homeDir\habitv\plugins" | Out-Null
Copy-Item $plugin[0].FullName "$homeDir\habitv\plugins"
$env:JAVA_TOOL_OPTIONS = '"-Duser.home=' + $homeDir + '" -Dhabitv.update.enabled=false -Dhabitv.update.url=http://127.0.0.1:1/'
$gui = Start-Process -FilePath $launcher -WorkingDirectory $homeDir -WindowStyle Hidden -PassThru
try {
    $ready = $false
    for ($i = 0; $i -lt 90; $i++) {
        Start-Sleep -Seconds 1
        $gui.Refresh()
        if ($gui.HasExited) { throw "GUI exited early with code $($gui.ExitCode)" }
        if ($gui.MainWindowTitle -eq 'habiTv' -and $gui.Responding) {
            $ready = $true
            break
        }
    }
    if (!$ready) { throw 'No responsive HabiTV window.' }
    $jvm = $gui.Modules | Where-Object ModuleName -eq 'jvm.dll'
    if ($jvm.FileName -ne (Join-Path $runtime 'bin\server\jvm.dll')) { throw 'Unexpected JVM.' }
    Write-Output 'HabiTV window responded using the installed JVM.'
} finally {
    if (!$gui.HasExited) { Stop-Process -Id $gui.Id }
}
& $python scripts/ci/smoke-download.py $plugin[0].FullName $launcher
if ($LASTEXITCODE) { throw 'Offline download failed.' }
