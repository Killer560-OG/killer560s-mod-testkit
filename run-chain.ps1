# Several runs of this checkout with one jar and the same flags, one after another:
#   ./run-chain.ps1 -Scenario '100-hx-session:,2310-hx-foo;100-hx-session:,2311-hx-bar' -ModUnderTest <jar> -Minutes 8
# Each filter (separated by ;) is a run of its own: build/chain/<n>/report/summary.md and cases/, build/chain/<n>/result.json, and
# a line in build/chain/summary.txt. build/chain/client-<m>.log is each client's log. Exit 0 only when every run passed.
#
# KM_REUSE_CLIENT=1 (off by default) puts the runs into one client, with the settings, files and harness state of a fresh client put
# back between them (docs/client-reuse.md). A client that fails a case, dies or cannot be shown clean is replaced, and a run that
# failed in a shared client is repeated once in a client of its own, whose result counts.
#
# There is never more than one client and none is ever idle, so one ticket for one client and the summed minutes covers the chain.
param(
    [Parameter(Mandatory = $true)][string]$Scenario,
    [string]$ModUnderTest = "",
    [string]$Minecraft = "",
    [string[]]$Extra = @(),
    [int]$Minutes = 10        # for ONE run, the client's start included
)
$here = $PSScriptRoot
$chain = Join-Path $here "build/chain"
$reuse = $env:KM_REUSE_CLIENT -eq "1"
# These need JVM flags of their own (build.gradle reads them off the filter) or a client nothing has run in.
$alone = '95-perf|95-mixin|(^|,|00-|65-)smoke|boot'
$filters = @($Scenario -split ';' | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" })
if ($filters.Count -eq 0) { Write-Host "No filter given"; exit 4 }
$pass = @{}
if ($ModUnderTest) { $pass.ModUnderTest = $ModUnderTest }
if ($Minecraft) { $pass.Minecraft = $Minecraft }
if ($Extra.Count -gt 0) { $pass.Extra = $Extra }

if (Test-Path $chain) { Remove-Item $chain -Recurse -Force }
New-Item -ItemType Directory -Force $chain | Out-Null
$summary = Join-Path $chain "summary.txt"
# The client gets its list of filters through the environment, which only a client this script's own process starts inherits.
$env:KM_NODAEMON = "1"
$began = Get-Date

function Write-Line([string]$text) {
    Write-Host "[chain] $text"
    [IO.File]::AppendAllText($summary, $text + "`n")
}

$next = 0
$clients = 0
$bad = 0
$repeat = $false
while ($next -lt $filters.Count) {
    $last = $next
    if ($reuse -and -not $repeat -and $filters[$next] -notmatch $alone) {
        while ($last + 1 -lt $filters.Count -and $filters[$last + 1] -notmatch $alone) { $last++ }
    }
    $repeat = $false
    $clients++
    $list = Join-Path $chain "client-$clients.txt"
    [IO.File]::WriteAllLines($list, [string[]]@($next..$last | ForEach-Object { "$($_ + 1)`t$($filters[$_])" }))
    $env:TESTKIT_CHAIN = $list
    $env:TESTKIT_STARTUP_RETRY = $null
    & (Join-Path $here "run-scenario.ps1") -Scenario $filters[$next] -TimeoutSeconds (60 * $Minutes * ($last - $next + 1)) @pass
    $code = $LASTEXITCODE
    if ($env:TESTKIT_PREPARE -eq "1") { exit $code }   # only the first client's start can be prepared
    Copy-Item (Join-Path $here "build/run/clientGameTest/logs/latest.log") (Join-Path $chain "client-$clients.log") -ErrorAction SilentlyContinue

    $first = $next
    while ($next -le $last) {
        $n = $next + 1
        $dir = Join-Path $chain "$n"
        $file = Join-Path $dir "result.json"
        $r = $null
        if (Test-Path $file) { $r = Get-Content $file -Raw -Encoding UTF8 | ConvertFrom-Json }
        $note = ""
        if (-not $r) {
            # The client went away in the middle of this run: keep what it had written.
            New-Item -ItemType Directory -Force $dir | Out-Null
            Copy-Item (Join-Path $here "build/testkit-report") (Join-Path $dir "report") -Recurse -Force -ErrorAction SilentlyContinue
            $note = "client gone, exit $code"
        } elseif ($r.rows -eq 0) {
            $note = "no case ran"
        } elseif (@($r.leaked).Count -gt 0) {
            $note = "left changed: " + (@($r.leaked) -join ", ")
        }
        $failed = -not $r -or $r.failed
        $where = if ($next -gt $first) { "used" } else { "fresh" }
        $line = "{0} {1} {2}s client {3} {4} [{5}] {6}" -f $n, $(if ($failed) { "FAIL" } else { "PASS" }), $(if ($r) { $r.seconds } else { "?" }), $clients, $where, $filters[$next], $note
        if ($failed -and $last -gt $first) {
            Write-Line "$line -> repeated in a client of its own"
            Move-Item $dir "$dir-shared"
            $repeat = $true
            break
        }
        Write-Line $line.Trim()
        if ($failed) { $bad++ }
        $next++
        if ($failed) { break }
        if ($r.stop -and $next -le $last) {
            Write-Line "  client $clients ends: $($r.stop)"
            break
        }
    }
}
$env:TESTKIT_CHAIN = $null
# A reader pointed at the usual place must not take the last run's report for the whole chain's.
Remove-Item (Join-Path $here "build/testkit-report/summary.md") -ErrorAction SilentlyContinue
Write-Line ("{0} run(s), {1} failed, {2} client(s), {3:0} s, reuse {4}" -f $filters.Count, $bad, $clients, ((Get-Date) - $began).TotalSeconds, $(if ($reuse) { "on" } else { "off" }))
if ($bad -gt 0) { exit 1 }
exit 0
