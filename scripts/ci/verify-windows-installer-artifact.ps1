# Verify Windows jpackage installer outputs before CI artifact upload.
# Usage: verify-windows-installer-artifact.ps1 -InstallerDir <installer-dir>
param(
	[Parameter(Mandatory = $true)]
	[string]$InstallerDir
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $InstallerDir -PathType Container)) {
	[Console]::Error.WriteLine("error: installer directory missing: $InstallerDir")
	exit 1
}

$msiFiles = @(Get-ChildItem -LiteralPath $InstallerDir -Filter '*.msi' -File -ErrorAction SilentlyContinue)
if ($msiFiles.Count -lt 1) {
	[Console]::Error.WriteLine("error: expected at least one .msi under $InstallerDir")
	Get-ChildItem -LiteralPath $InstallerDir -Force | Format-Table Name, Length | Out-String | Write-Host
	exit 1
}

if ($msiFiles.Count -gt 1) {
	Write-Warning "multiple .msi files found; verifying all"
}

$expected = [byte[]](0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)
foreach ($msi in $msiFiles) {
	Write-Host "Verifying $($msi.Name)"
	if ($msi.Length -le 0) {
		[Console]::Error.WriteLine("error: empty package: $($msi.FullName)")
		exit 1
	}
	# MSI containers start with the little-endian compound-document signature.
	$stream = [System.IO.File]::OpenRead($msi.FullName)
	try {
		$header = New-Object byte[] 8
		$read = $stream.Read($header, 0, 8)
		if ($read -ne 8) {
			[Console]::Error.WriteLine("error: unable to read MSI header: $($msi.FullName)")
			exit 1
		}
		for ($i = 0; $i -lt 8; $i++) {
			if ($header[$i] -ne $expected[$i]) {
				[Console]::Error.WriteLine("error: not a valid MSI compound document: $($msi.FullName)")
				exit 1
			}
		}
	} finally {
		$stream.Dispose()
	}
}

Write-Host "Windows installer verification OK ($($msiFiles.Count) package(s))"
exit 0
