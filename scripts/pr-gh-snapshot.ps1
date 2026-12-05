# Deterministic live PR snapshot for orchestration (read-only GitHub).
# Usage: pwsh -File scripts/pr-gh-snapshot.ps1 -Repo owner/name -PrNumber 243
# Prints JSON to stdout.

param(
    [Parameter(Mandatory = $true)]
    [string] $Repo,
    [Parameter(Mandatory = $true)]
    [int] $PrNumber
)

$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    Write-Error "pr-gh-snapshot: gh CLI required"
    exit 1
}

$prJson = gh pr view $PrNumber --repo $Repo --json number,title,isDraft,baseRefName,headRefName,headRefOid,body,reviewRequests,reviews,statusCheckRollup | ConvertFrom-Json
$issueComments = @(gh api "repos/$Repo/issues/$PrNumber/comments" --paginate | ConvertFrom-Json)
if ($issueComments.Count -eq 1 -and $null -eq $issueComments[0].id) { $issueComments = @() }

$owner, $name = $Repo.Split("/", 2)
$nodes = [System.Collections.Generic.List[object]]::new()
$cursor = $null
do {
    $afterArg = if ($cursor) { ', $after: String' } else { '' }
    $afterVar = if ($cursor) { ', after: $after' } else { '' }
    $gql = @"
query(`$owner: String!, `$name: String!, `$number: Int!$afterArg) {
  repository(owner: `$owner, name: `$name) {
    pullRequest(number: `$number) {
      reviewThreads(first: 100$afterVar) {
        pageInfo { hasNextPage endCursor }
        nodes { isResolved isOutdated path }
      }
    }
  }
}
"@
    $ghArgs = @(
        'api', 'graphql',
        '-f', "query=$gql",
        '-f', "owner=$owner",
        '-f', "name=$name",
        '-F', "number=$PrNumber"
    )
    if ($cursor) {
        $ghArgs += @('-f', "after=$cursor")
    }
    $threadsRaw = & gh @ghArgs | ConvertFrom-Json
    $page = $threadsRaw.data.repository.pullRequest.reviewThreads
    foreach ($n in @($page.nodes)) { $nodes.Add($n) }
    if ($page.pageInfo.hasNextPage) {
        $cursor = $page.pageInfo.endCursor
    } else {
        $cursor = $null
    }
} while ($cursor)

$unresolved = @($nodes | Where-Object { -not $_.isResolved }).Count
$outdated = @($nodes | Where-Object { $_.isOutdated }).Count
$total = @($nodes).Count

$bodyOk = $false
$env:PR_BODY = $prJson.body
# Redirect all streams: Write-Host uses the information stream and bypasses | Out-Null alone.
& "$PSScriptRoot/validate-pr-public-body.ps1" *>$null
if ($LASTEXITCODE -eq 0) { $bodyOk = $true }

function Format-UtcIsoTimestamp($value) {
    if ($null -eq $value -or "$value" -eq '') { return '' }
    if ($value -is [datetime]) {
        return ([datetime]$value).ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
    }
    $parsed = [datetime]::MinValue
    if ([datetime]::TryParse("$value", [ref]$parsed)) {
        return $parsed.ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
    }
    return [string]$value
}

$headCommittedAt = ''
try {
    $headCommit = gh api "repos/$Repo/commits/$($prJson.headRefOid)" | ConvertFrom-Json
    if ($headCommit.commit.committer.date) {
        $headCommittedAt = Format-UtcIsoTimestamp $headCommit.commit.committer.date
    } elseif ($headCommit.commit.author.date) {
        $headCommittedAt = Format-UtcIsoTimestamp $headCommit.commit.author.date
    }
} catch {
    $headCommittedAt = ''
}

$classify = & "$PSScriptRoot/pr-classify-review-sources.ps1" `
    -HeadSha $prJson.headRefOid `
    -HeadCommittedAt $headCommittedAt `
    -Reviews $prJson.reviews `
    -IssueComments $issueComments `
    -StatusRollup $prJson.statusCheckRollup

$out = [ordered]@{
    repository                   = $Repo
    pr_number                    = $prJson.number
    title                        = $prJson.title
    is_draft                     = $prJson.isDraft
    base                         = $prJson.baseRefName
    head_branch                  = $prJson.headRefName
    head_sha                     = $prJson.headRefOid
    body_policy_ok               = $bodyOk
    review_threads               = [ordered]@{
        total      = $total
        unresolved = $unresolved
        outdated   = $outdated
    }
    review_requests              = $prJson.reviewRequests
    reviews                      = $prJson.reviews
    status_check_rollup          = $prJson.statusCheckRollup
    review_sources               = $classify.review_sources
    reviewer_requests            = $classify.reviewer_requests
    substantive_review_on_head   = $classify.substantive_review_on_head
    final_review_gate_eligible   = $classify.final_review_gate_eligible
    iterative_review_on_head     = $classify.iterative_review_on_head
}

$out | ConvertTo-Json -Depth 12 -Compress

exit 0
