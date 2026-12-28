param(
    [Parameter(Mandatory = $false)]
    [Alias("StaticRepoPath")]
    [string]$RepositoryPath,
    [switch]$SkipToolDownloads
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Join-PathSegments {
    param(
        [string]$BasePath,
        [string[]]$Segments
    )

    $path = $BasePath
    foreach ($segment in $Segments) {
        $path = Join-Path $path $segment
    }
    return $path
}

function Write-Utf8NoBomLines {
    param(
        [string]$Path,
        [string[]]$Lines
    )

    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllLines($Path, $Lines, $encoding)
}

function Write-Utf8NoBomText {
    param(
        [string]$Path,
        [string]$Content
    )

    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $Content, $encoding)
}

function Get-RepoRoot {
    $scriptDirectory = Split-Path -Parent $PSCommandPath
    return (Resolve-Path (Join-Path $scriptDirectory "..\..")).Path
}

function Resolve-RepositoryPath {
    param([string]$ExplicitPath)

    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        $normalized = $ExplicitPath.Trim() -replace '\\', '/'
        if (-not [System.IO.Path]::IsPathRooted($normalized)) {
            throw "RepositoryPath must be an absolute path. Got: $ExplicitPath"
        }
        return $normalized
    }

    $habitvRoot = Get-RepoRoot
    Push-Location $habitvRoot
    try {
        $evaluated = (& mvn help:evaluate "-Dexpression=habitv.static.repo.path" -q "-DforceStdout" | Select-Object -Last 1).Trim()
        if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($evaluated)) {
            throw "Unable to evaluate habitv.static.repo.path."
        }
        return ($evaluated -replace '\\', '/')
    }
    finally {
        Pop-Location
    }
}

function Assert-RepositoryReady {
    param([string]$RepositoryRootOs)

    if (-not (Test-Path -Path $RepositoryRootOs -PathType Container)) {
        throw "Static repository path does not exist: $RepositoryRootOs. Run Maven deploy before the publisher module."
    }

    $mavenArtifacts = Join-PathSegments $RepositoryRootOs @("com", "dabi", "habitv")
    if (-not (Test-Path -Path $mavenArtifacts -PathType Container)) {
        throw "Maven artifacts are missing under $mavenArtifacts. Deploy reactor modules before static-repo-publisher."
    }

    $artifactDirs = @(Get-ChildItem -Path $mavenArtifacts -Directory -ErrorAction SilentlyContinue)
    if ($artifactDirs.Count -eq 0) {
        throw "No plugin artifacts found under $mavenArtifacts."
    }
}

function Get-PluginArtifactIds {
    $pluginsPom = Join-PathSegments (Get-RepoRoot) @("plugins", "pom.xml")
    $content = Get-Content -Path $pluginsPom -Raw
    $ids = [regex]::Matches($content, '<module>([^<]+)</module>') |
        ForEach-Object { $_.Groups[1].Value } |
        Where-Object { $_ -ne 'plugin-tester' }
    return $ids | Sort-Object
}

function Write-Utf8NoBomLines {
    param(
        [string]$Path,
        [string[]]$Lines
    )

    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllLines($Path, $Lines, $utf8NoBom)
}

function Write-PluginsTxt {
    param([string]$RepositoryRoot, [string[]]$PluginIds)

    $path = Join-Path $RepositoryRoot "plugins.txt"
    $lines = @("# Habitv plugin artifact ids (one per line, matches Maven artifactId)") + $PluginIds
    Write-Utf8NoBomLines -Path $path -Lines $lines
    Write-Host "Wrote $path ($($PluginIds.Count) plugins)"
}

function Get-BuildSortKeyFromFileName {
    param([string]$FileName)

    if ($FileName -match '-(\d{8}\.\d{6}-\d+)(?:-all)?\.jar$') {
        $buildId = $Matches[1]
        $parts = $buildId.Split('-', 2)
        if ($parts.Length -eq 2) {
            $dateTimeParts = $parts[0].Split('.', 2)
            if ($dateTimeParts.Length -eq 2) {
                $datePart = $dateTimeParts[0]
                $timePart = [int]$dateTimeParts[1]
                $buildNumber = [long]$parts[1]
                $allPenalty = if ($FileName.EndsWith('-all.jar')) { 1 } else { 0 }
                return "1:{0}.{1:D6}-{2:D10}:{3}:{4}" -f $datePart, $timePart, $buildNumber, (-1 * $allPenalty), $FileName
            }
        }
        return "0:{0}" -f $FileName
    }

    return "0:{0}" -f $FileName
}

function Get-LatestSnapshotJar {
    param([string]$VersionDir)

    $jars = @(Get-ChildItem -Path $VersionDir -Filter "*.jar" -File |
        Where-Object { $_.Name -notmatch '(-sources|-javadoc)\.jar$' })
    if ($jars.Count -eq 0) {
        return $null
    }

    return ($jars | Sort-Object { Get-BuildSortKeyFromFileName $_.Name } | Select-Object -Last 1)
}

function Get-Sha256Checksum {
    param([string]$Path)

    $hash = (Get-FileHash -Path $Path -Algorithm SHA256).Hash
    return "sha256:" + $hash.ToLowerInvariant()
}

function Build-ManifestLines {
    param([string]$RepositoryRoot, [string[]]$PluginIds, [hashtable]$ToolChecksums)

    $lines = New-Object System.Collections.Generic.List[string]
    $lines.Add("# Generated by scripts/static-repo/publish-repository-extras.ps1")
    $lines.Add("# type|groupId|artifactId|version|packaging|relativeUrl|checksum")

    $groupPath = Join-PathSegments $RepositoryRoot @("com", "dabi", "habitv")
    foreach ($artifactId in $PluginIds) {
        $artifactDir = Join-Path $groupPath $artifactId
        if (-not (Test-Path $artifactDir)) {
            Write-Warning "Skipping manifest plugin $artifactId (not deployed under com/dabi/habitv)"
            continue
        }
        $versionDirs = Get-ChildItem -Path $artifactDir -Directory | Sort-Object Name -Descending
        foreach ($versionDir in $versionDirs) {
            $jar = Get-LatestSnapshotJar -VersionDir $versionDir.FullName
            if ($null -eq $jar) {
                continue
            }
            $relative = "com/dabi/habitv/$artifactId/$($versionDir.Name)/$($jar.Name)"
            $relative = $relative -replace '\\', '/'
            $checksum = Get-Sha256Checksum -Path $jar.FullName
            $lines.Add("plugin|com.dabi.habitv|$artifactId|$($versionDir.Name)|jar|$relative|$checksum")
            break
        }
    }

    $pending = $ToolChecksums.Clone()
    $toolsRoot = Join-Path $RepositoryRoot "tools"
    if (Test-Path $toolsRoot) {
        Get-ChildItem -Path $toolsRoot -Directory | ForEach-Object {
            $toolName = $_.Name
            Get-ChildItem -Path $_.FullName -Directory | ForEach-Object {
                $version = $_.Name
                $archives = @(Get-ChildItem -LiteralPath $_.FullName -Filter "*.zip" -Force -File)
                if ($archives.Count -gt 1) {
                    throw "Multiple tool archives for $toolName $version."
                }
                if ($archives.Count -eq 1) {
                    $zip = $archives[0]
                    if ($zip.Name -cne "$toolName.zip") {
                        throw "Unexpected archive name for $toolName $version."
                    }
                    $relative = "tools/$toolName/$version/$($zip.Name)" -replace '\\', '/'
                    $checksum = Get-Sha256Checksum -Path $zip.FullName
                    $key = "$toolName/$version"
                    if ($pending.ContainsKey($key)) {
                        if ($pending[$key] -ne $checksum) {
                            throw "Tool archive changed during publication: $relative"
                        }
                        $pending.Remove($key)
                    }
                    $lines.Add("tool|com.dabi.habitv|$toolName|$version|zip|$relative|$checksum")
                }
            }
        }
    }

    foreach ($key in $pending.Keys) {
        if ($pending[$key]) { throw "Tool archive disappeared during publication: $key" }
    }
    return $lines
}

function Write-Manifest {
    param([string]$RepositoryRoot, [string[]]$PluginIds, [hashtable]$ToolChecksums)

    $path = Join-Path $RepositoryRoot "habitv-update-manifest.properties"
    $lines = Build-ManifestLines -RepositoryRoot $RepositoryRoot -PluginIds $pluginIds -ToolChecksums $ToolChecksums
    Write-Utf8NoBomLines -Path $path -Lines $lines
    Write-Host "Wrote $path ($($lines.Count) lines)"
}

function Read-ToolSourceProperties {
    $path = Join-Path (Split-Path -Parent $PSCommandPath) "tool-sources.properties"
    $map = @{}
    foreach ($line in Get-Content -Path $path) {
        $trimmed = $line.Trim()
        if ($trimmed -eq "" -or $trimmed.StartsWith("#")) {
            continue
        }
        if ($trimmed -match '^([^.]+)\.([^=]+)=(.*)$') {
            $currentId = $matches[1]
            $key = $matches[2]
            $value = $matches[3]
            if (-not $map.ContainsKey($currentId)) {
                $map[$currentId] = @{}
            }
            $map[$currentId][$key] = $value
        }
    }
    return $map
}

function Publish-ToolZip {
    param(
        [string]$RepositoryRoot,
        [string]$ArtifactId,
        [hashtable]$Config,
        [hashtable]$ToolChecksums
    )

    if ($Config.ContainsKey("skip") -and $Config["skip"] -eq "true") {
        Write-Warning "Skipping tool $ArtifactId : $($Config['note'])"
        return
    }
    if ($Config["type"] -eq "skip") {
        Write-Warning "Skipping tool $ArtifactId : $($Config['note'])"
        return
    }

    if ($Config["type"] -notin @("url", "zip")) {
        throw "Unsupported tool type $($Config['type']) for $ArtifactId"
    }
    $version = $Config["version"]
    $key = "$ArtifactId/$version"
    # A missing optional download must not acquire an unrelated archive.
    $ToolChecksums[$key] = $null
    $destDir = Join-PathSegments $RepositoryRoot @("tools", $ArtifactId, $version)
    $zipPath = Join-Path $destDir "$ArtifactId.zip"
    if (Test-Path -LiteralPath $zipPath) {
        $manifest = Join-Path $RepositoryRoot "habitv-update-manifest.properties"
        $prefix = "tool|com.dabi.habitv|$ArtifactId|$version|zip|tools/$ArtifactId/$version/$ArtifactId.zip|"
        $rows = @(Get-Content -LiteralPath $manifest | Where-Object { $_.StartsWith($prefix) })
        $expected = $rows | ForEach-Object { $_.Substring($prefix.Length) -replace '^sha256:', '' }
        $actual = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash
        if ($rows.Count -ne 1 -or $expected -ne $actual) {
            throw "Cannot verify existing archive for $ArtifactId $version. Use a fresh staging directory."
        }
        $ToolChecksums[$key] = "sha256:$actual"
        Write-Host "Keeping verified tool $ArtifactId $version. Stage changes in a fresh directory."
        return
    }

    $tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("habitv-tool-" + [guid]::NewGuid().ToString())
    New-Item -Path $tempRoot -ItemType Directory | Out-Null

    try {
        $packagedExe = $Config["packagedExeName"]
        $localExe = Join-Path $tempRoot $packagedExe

        $downloadZip = Join-Path $tempRoot "download.zip"
        $download = if ($Config["type"] -eq "url") { $localExe } else { $downloadZip }
        try {
            Invoke-WebRequest -Uri $Config["url"] -OutFile $download -UseBasicParsing
        }
        catch {
            if (Test-Path -LiteralPath $zipPath) { throw }
            Write-Warning "Failed to download optional tool ${ArtifactId}: $($_.Exception.Message)"
            return
        }
        if ($Config["type"] -eq "zip") {
            Expand-Archive -Path $downloadZip -DestinationPath $tempRoot -Force
            $inner = Join-PathSegments $tempRoot (($Config["innerPath"] -split '[\\/]') | Where-Object { $_ -ne '' })
            if (-not (Test-Path $inner)) {
                throw "Expected file not found in archive: $($Config['innerPath'])"
            }
            Copy-Item -Path $inner -Destination $localExe -Force
        }

        # Build beside the destination so the final move cannot cross filesystems.
        New-Item -Path $destDir -ItemType Directory -Force | Out-Null
        $staged = Join-Path $destDir ([System.IO.Path]::GetRandomFileName() + ".tmp")
        Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
        $archive = [System.IO.Compression.ZipFile]::Open($staged, [System.IO.Compression.ZipArchiveMode]::Create)
        try {
            try {
                [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $localExe, $packagedExe)
            }
            finally {
                $archive.Dispose()
            }
            $ToolChecksums[$key] = Get-Sha256Checksum -Path $staged
            [System.IO.File]::Move($staged, $zipPath)
            $staged = $null
        }
        finally {
            if ($staged) { [System.IO.File]::Delete($staged) }
        }
        Write-Host "Published tool $ArtifactId $version -> $zipPath"
    }
    finally {
        Remove-Item -Path $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
}

function Write-DirectoryIndexHtml {
    param([string]$DirectoryPath)

    $entries = Get-ChildItem -Path $DirectoryPath | Sort-Object { -not $_.PSIsContainer }, Name
    $html = New-Object System.Text.StringBuilder
    [void]$html.AppendLine("<!DOCTYPE html>")
    [void]$html.AppendLine("<html><head><meta charset=""UTF-8""/><title>Index of /</title></head><body>")
    [void]$html.AppendLine("<h1>Index of /</h1>")
    [void]$html.AppendLine("<pre><a href=""../"">Parent Directory</a>")
    foreach ($entry in $entries) {
        $name = $entry.Name
        if ($entry.PSIsContainer) {
            $name = "$name/"
        }
        [void]$html.AppendLine("<a href=""$name"">$name</a>")
    }
    [void]$html.AppendLine("</pre></body></html>")
    Write-Utf8NoBomText -Path (Join-Path $DirectoryPath "index.html") -Content $html.ToString()
}

function Write-AllIndexHtml {
    param([string]$RepositoryRoot)

    Get-ChildItem -Path $RepositoryRoot -Recurse -Directory | ForEach-Object {
        Write-DirectoryIndexHtml -DirectoryPath $_.FullName
    }
    Write-DirectoryIndexHtml -DirectoryPath $RepositoryRoot
    Write-Host "Generated index.html files under $RepositoryRoot"
}

$repositoryRoot = Resolve-RepositoryPath -ExplicitPath $RepositoryPath
$repositoryRootOs = ($repositoryRoot -replace '/', [System.IO.Path]::DirectorySeparatorChar)

Assert-RepositoryReady -RepositoryRootOs $repositoryRootOs

$pluginIds = Get-PluginArtifactIds

$toolChecksums = @{}
if (-not $SkipToolDownloads) {
    $toolSources = Read-ToolSourceProperties
    foreach ($artifactId in $toolSources.Keys | Sort-Object) {
        Publish-ToolZip -RepositoryRoot $repositoryRootOs -ArtifactId $artifactId -Config $toolSources[$artifactId] -ToolChecksums $toolChecksums
    }
}
else {
    Write-Host "Skipping tool downloads (-SkipToolDownloads)."
}

Write-Manifest -RepositoryRoot $repositoryRootOs -PluginIds $pluginIds -ToolChecksums $toolChecksums
Write-PluginsTxt -RepositoryRoot $repositoryRootOs -PluginIds $pluginIds
Write-AllIndexHtml -RepositoryRoot $repositoryRootOs

Write-Host "Done. Repository root: $repositoryRoot"
