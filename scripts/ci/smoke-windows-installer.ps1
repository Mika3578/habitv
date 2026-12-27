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
$version = @(Get-Content (Join-Path $runtime 'release') | Where-Object { $_ -match '^JAVA_VERSION=' })
if ($version.Count -ne 1 -or $version[0] -notmatch '^JAVA_VERSION="21(?:[.+-][^"]+)?"$') {
    throw "Expected bundled Java 21, found $version"
}
Write-Output $version[0]
$homeDir = Join-Path $env:RUNNER_TEMP 'gui-profile'
New-Item -ItemType Directory -Path "$homeDir\habitv\plugins" | Out-Null
Copy-Item $plugin[0].FullName "$homeDir\habitv\plugins"
# The flag disables JAR updates only. Confine tool update attempts to
# loopback in the disposable profile, without serving an update manifest.
$env:JAVA_TOOL_OPTIONS = '"-Duser.home=' + $homeDir + '" -Dhabitv.update.enabled=false -Dhabitv.update.url=http://127.0.0.1:1/'
$gui = Start-Process -FilePath $launcher -WorkingDirectory $homeDir -WindowStyle Hidden -PassThru
try {
    $ready = $false
    for ($i = 0; $i -lt 90; $i++) {
        Start-Sleep -Seconds 1
        # The native launcher can delegate to another process in the installation.
        $windows = @(Get-Process -Name habiTv -ErrorAction SilentlyContinue |
            Where-Object { $_.Path -eq $launcher })
        $window = $windows | Where-Object { $_.MainWindowTitle -eq 'habiTv' -and $_.Responding } |
            Select-Object -First 1
        if ($window) {
            $ready = $true
            break
        }
        if (!$windows.Count -and $gui.HasExited -and $i -ge 5) {
            throw "GUI exited early with code $($gui.ExitCode)"
        }
        if ($i % 15 -eq 0) {
            $windows | Select-Object Id, MainWindowTitle, Responding | Format-Table
        }
    }
    if (!$ready) {
        Get-Content "$homeDir\habitv\habiTv.log" -Tail 30 -ErrorAction SilentlyContinue
        throw 'No responsive HabiTV window.'
    }
    $jvm = $window.Modules | Where-Object ModuleName -eq 'jvm.dll'
    if ($jvm.FileName -ne (Join-Path $runtime 'bin\server\jvm.dll')) { throw 'Unexpected JVM.' }
    Write-Output 'HabiTV window responded using the installed JVM.'
} finally {
    Get-Process -Name habiTv -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq $launcher } | Stop-Process -ErrorAction SilentlyContinue
}
& $python scripts/ci/smoke-download.py $plugin[0].FullName $launcher
if ($LASTEXITCODE) { throw 'Offline download failed.' }
