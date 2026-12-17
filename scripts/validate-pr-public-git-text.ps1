# Ready-gate helper for public git text (title, commit subjects, PR body).
# Format and template structure only — no forbidden-word lists.
#
# Usage:
#   pwsh -File scripts/validate-pr-public-git-text.ps1 -Title "fix(novo19): add local helper" -BodyFile body.md -CommitsFile subjects.txt
#   pwsh -File scripts/validate-pr-public-git-text.ps1 -Pr 314 -Repo Mika3578/habitv
# Exit 0 if OK, 1 if Ready should be blocked.

param(
    [string] $Title = $env:PR_TITLE,
    [string] $Body = $env:PR_BODY,
    [string] $BodyFile = "",
    [string] $Commits = $env:PR_COMMIT_SUBJECTS,
    [string] $CommitsFile = "",
    [string] $Pr = "",
    [string] $Repo = ""
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
if (-not $Root) {
    $Root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
}
$ValidateCommit = Join-Path $Root "scripts/validate-conventional-commit.sh"

function Fail([string] $Message) {
    Write-Host "pr-public-git-text: FAIL: $Message"
    exit 1
}

function Ok([string] $Message) {
    Write-Host "pr-public-git-text: $Message"
}

if ($BodyFile) {
    $Body = Get-Content -Raw -LiteralPath $BodyFile
}
if ($CommitsFile) {
    $Commits = Get-Content -Raw -LiteralPath $CommitsFile
}

if ($Pr) {
    $repoArgs = @()
    if ($Repo) {
        $repoArgs = @("--repo", $Repo)
    }
    $Title = gh pr view $Pr @repoArgs --json title --jq .title
    $Body = gh pr view $Pr @repoArgs --json body --jq .body
    $Commits = gh pr view $Pr @repoArgs --json commits --jq ".commits[].messageHeadline"
}

if ([string]::IsNullOrWhiteSpace($Title)) { Fail "missing PR title" }
if ([string]::IsNullOrWhiteSpace($Body)) { Fail "missing PR body" }
if ([string]::IsNullOrWhiteSpace($Commits)) { Fail "missing commit subjects" }

$BodyCore = $Body
$BodyCore = [regex]::Replace($BodyCore, "(?s)<!-- This is an auto-generated description by cubic.*", "")
$BodyCore = [regex]::Replace($BodyCore, "(?ms)^## Summary by cubic\s*.*", "")
$BodyCore = [regex]::Replace($BodyCore, "(?ms)^## Summary by Sourcery\s*.*", "")
$BodyCore = [regex]::Replace($BodyCore, "(?ms)^## Summary by Cursor\s*.*", "")

foreach ($heading in @("Summary", "Scope", "Changes", "Validation")) {
    if ($BodyCore -notmatch "(?m)^## $heading\s*$") {
        Fail "PR body missing required heading: ## $heading"
    }
}

$validationBlock = [regex]::Match($BodyCore, "(?ms)^## Validation\s*(.*?)(?=^## |\z)").Groups[1].Value
if ($validationBlock -notmatch '`[^`]+`') {
    Fail "Validation section must include at least one command in backticks"
}

function Test-Conventional([string] $Subject) {
    & bash $ValidateCommit $Subject 1>$null 2>$null
    return ($LASTEXITCODE -eq 0)
}

if (-not (Test-Conventional $Title)) {
    & bash $ValidateCommit $Title
    Fail "PR title is not a valid Conventional Commit subject"
}
Ok "title OK"

foreach ($subject in ($Commits -split "`r?`n")) {
    if ([string]::IsNullOrWhiteSpace($subject)) { continue }
    if (-not (Test-Conventional $subject)) {
        & bash $ValidateCommit $subject
        Fail "commit subject is not a valid Conventional Commit subject: $subject"
    }
}
Ok "commit subjects OK"
Ok "body template sections OK"
Ok "PASS"
exit 0
