param(
    [string]$Repo = "nameyu11111/zangu-dividend-ledger"
)

$ErrorActionPreference = "Stop"

Write-Host "Repository: $Repo"
Write-Host ""
Write-Host "== Forks =="
$forks = gh api "repos/$Repo/forks" --paginate --jq '.[] | [.full_name, .pushed_at, .html_url] | @tsv'
if ([string]::IsNullOrWhiteSpace(($forks -join ""))) {
    Write-Host "No forks yet."
} else {
    $forks
}

Write-Host ""
Write-Host "== Open pull requests =="
$prs = gh pr list --repo $Repo --state open --limit 50 --json number,title,author,url | ConvertFrom-Json
if ($prs.Count -eq 0) {
    Write-Host "No open pull requests."
} else {
    $prs | Select-Object number, title, @{n = "author"; e = { $_.author.login } }, url | Format-Table -AutoSize
}

Write-Host ""
Write-Host "Review checklist: MAINTAINING.md"
Write-Host "Attribution: CONTRIBUTORS.md"
