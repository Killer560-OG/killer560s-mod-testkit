# Runs one gametest scenario and guarantees it cleans up after itself.
#
# killer560 (2026-09-28): "can you make it so i dont have to manually close out every time the game freezes.
# I have to manually go in and do it and it is very annoying."
#
# A scenario opens a real Minecraft window on his desktop. When one hangs - and several have - Gradle sits
# there waiting forever and the window stays on screen until he kills it by hand. That is my mess appearing
# on his machine, so cleaning it up is my job and it should not depend on me remembering.
#
# This wraps a run in a hard deadline and kills the client if it overruns. It only ever kills a javaw whose
# command line contains this testkit's own path, so a game he is actually playing is never a candidate - the
# same identification the window placer already uses, and for the same reason.

#
# Parameters beyond the scenario filter (all optional):
#   -Suite <name>        a named filter from suites.properties instead of -Scenario
#   -Port <n>            this checkout's server port (Hx bridge on n+5); sticks for later runs of this checkout
#   -Window <x,y,w,h>    where to put the client window, "off", or "auto"/empty (the default): claim a screen slot -
#                        a quadrant of the configured screen (windowScreen in testkit.properties: auto = the second
#                        monitor, else the primary one), or a finer grid while more than 4 runs are live
#   -Extra <args>        anything else for gradle, e.g. -Extra "-Pnogrim","-PseedConfig=C:/x"
#   -ModUnderTest <jar>  any Fabric mod jar. Default: the newest snapshot folder under jarsDir holding a jar that
#                        matches modJarPattern (testkit.properties; get-mod.ps1 fills it), falling back to the
#                        modSource checkout's build/libs. Pass it explicitly when it matters.
#   -Minecraft <ver>     26.3 (default) or 26.2. Passes -Pminecraft_version and picks that version's jar. When it is
#                        not given and -ModUnderTest is, it is read from the jar's fabric.mod.json (depends.minecraft);
#                        a jar whose range excludes the run's version is refused, because loader would only refuse it later.
#   -TimeoutSeconds <n>  deadline of the whole run. Not given: twice the known time of the listed cases (caseSecs in
#                        testkit.properties) plus 180 s start-up, never under 240 (tools/deadline.ps1). Printed either way.
#   -NoMod               run WITHOUT any mod (no -PmodUnderTest): a baseline, e.g. for 65-smoke-join-fingerprint.
#   -ProgressMinutes <n> no-progress watchdog (default 20, env TESTKIT_PROGRESS_MINUTES, 0 = off): once a client exists, a
#                        run whose client log gets no test-thread line for n minutes is killed (whole process tree) and
#                        ends as a FAIL "hung" (exit 5, a FAIL row in summary.md). The deadline kills the whole tree too.
#   TESTKIT_PREPARE=1    (environment) Gradle's part of the run only, no client: the next run here with the same arguments
#                        starts its client at once ("Prepared runs" in docs/LESSONS-RUNNING.md). Exit 0 when that is ready.

param(
    [string]$Scenario = "",
    [string]$Suite = "",
    [int]$Port = 0,
    [string]$Window = "",
    [switch]$ShowWindow,   # watch the run: by default the client window is hidden (-Dtestkit.hiddenWindow); env TESTKIT_SHOW_WINDOW=1 does the same
    [string[]]$Extra = @(),
    [string]$ModUnderTest = "",
    [string]$Minecraft = "26.3",
    [int]$TimeoutSeconds = 240,
    [int]$ProgressMinutes = -1,
    [switch]$NoMod
)
if ($ProgressMinutes -lt 0) {
    $ProgressMinutes = 20
    if ($env:TESTKIT_PROGRESS_MINUTES) { $ProgressMinutes = [int]$env:TESTKIT_PROGRESS_MINUTES }
}
$runStart = Get-Date
# A hidden window (the default) has no place on the screen: nothing claims a tile or looks for it.
$hidden = -not $ShowWindow -and $env:TESTKIT_SHOW_WINDOW -ne "1"
$prepare = $env:TESTKIT_PREPARE -eq "1"
if ($hidden -or $prepare) { $Window = "off" }
if ($ModUnderTest -and (Test-Path 'C:\Users\Hunter\km-scripts\runtimegate.ps1') -and (& 'C:\Users\Hunter\km-scripts\runtimegate.ps1' -Jar $ModUnderTest -Scenario $Scenario -Checkout $PSScriptRoot)) { Write-Host 'skipped by runtimegate'; exit 0 }

$here = $PSScriptRoot
. (Join-Path $here "tools/testkit-config.ps1")
$cfg = Get-TestkitConfig $here
if (-not $PSBoundParameters.ContainsKey('TimeoutSeconds') -and $Scenario -ne "") {
    . (Join-Path $here "tools/deadline.ps1")
    $derived = Get-DerivedDeadline $Scenario $cfg.caseSecs
    $TimeoutSeconds = $derived.Seconds
    Write-Host "Deadline $TimeoutSeconds s from the case list: $($derived.CaseSeconds) s of cases ($($derived.Timed) timed, $($derived.Untimed) assumed) x2 + 180, at least 240"
}

if ($NoMod) {
    $ModUnderTest = ""
} elseif ($ModUnderTest -eq "") {
    # The old default named a jar in the mod's build/libs, which the mod's own builds overwrite mid-run and which
    # does not exist at all while the mod is being rebuilt. Snapshots under jarsDir do not move.
    $ModUnderTest = Find-TestkitSnapshotJar $cfg $Minecraft
    if (-not $ModUnderTest) {
        $built = Get-ChildItem -Path "$($cfg.modSource)/build/libs" -Filter ($cfg.modJarPattern.Replace("{mc}", $Minecraft)) -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -notlike "*-testing.jar" } |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($built) { $ModUnderTest = $built.FullName.Replace('\', '/') }
    }
    if (-not $ModUnderTest) {
        Write-Host ("No mod jar for Minecraft $Minecraft : nothing matching " + $cfg.modJarPattern.Replace("{mc}", $Minecraft) +
            " under $($cfg.jarsDir)/*/ or $($cfg.modSource)/build/libs.")
        Write-Host "Run ./get-mod.ps1 to build killer560s-mod into jarsDir, pass -ModUnderTest <your jar>, or -NoMod."
        exit 4
    }
}
# One jar, or several as a comma list (a mod and the libraries it needs); the first is "the" mod under test.
$jarList = @()
if (-not $NoMod) { $jarList = @($ModUnderTest -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' }) }
foreach ($j in $jarList) {
    if (-not (Test-Path $j)) {
        Write-Host "Mod under test not found: $j"
        exit 4
    }
}
$modInfo = $null
$infos = @()
foreach ($j in $jarList) {
    $info = Get-ModJarInfo $j
    if (-not $info) {
        Write-Host "Mod under test $j has no readable fabric.mod.json - is it a Fabric mod jar?"
        exit 4
    }
    $infos += $info
}
if ($infos.Count -gt 0) {
    $modInfo = $infos[0]
    # Any mod: the Minecraft version follows the jar unless -Minecraft was given. Both versions in range (">=26.2")
    # keeps the default.
    if (-not $PSBoundParameters.ContainsKey('Minecraft')) {
        $fits = @(@("26.3", "26.2") | Where-Object { (Test-McRange $modInfo.Minecraft $_) -eq $true })
        if ($fits.Count -eq 1) { $Minecraft = $fits[0] }
    }
    foreach ($info in $infos) {
        if ((Test-McRange $info.Minecraft $Minecraft) -eq $false) {
            Write-Host "Mod under test $($info.Id) declares minecraft '$($info.Minecraft)', which excludes this run's -Minecraft $Minecraft"
            exit 4
        }
    }
}
# killer560s-mod's jars carry their Minecraft version in the classifier (-26.3-cheat / -26.2-legit) and their
# fabric.mod.json ranges are mutually exclusive, so a mismatch is a client that refuses to start.
$leaf = ""
if (-not $NoMod) { $leaf = Split-Path $jarList[0] -Leaf }
if (($leaf -match '-(\d+\.\d+(?:\.\d+)?)-(cheat|legit)\.jar$') -and ($Matches[1] -ne $Minecraft)) {
    Write-Host "Mod under test $leaf is built for Minecraft $($Matches[1]), but this run is -Minecraft $Minecraft"
    exit 4
}
if ($Scenario -ne "" -and $Suite -ne "") {
    Write-Host "Give -Scenario or -Suite, not both"
    exit 4
}
# With a TRAILING SLASH. Without it a checkout path like .../killer560s-mod-testkit is a prefix of the sibling checkouts
# (-pzA, -pzB, -wt/1, ...), so this script's freeze watcher and deadline cleanup also matched - and killed - other
# checkouts' clients mid-run. Found 2026-10-04 with three checkouts running at once.
$marker = $here.Replace('\', '/').TrimEnd('/') + '/'

function Get-TestJavas([string]$kind) {
    # BOTH java.exe and javaw.exe.
    #
    # The gametest client runs as java.exe - confirmed 2026-09-29, when pid 38312 WAS the client and this
    # function could not see it. Every protection in this script was therefore inert: the freeze watcher never
    # found an unresponsive client and the deadline cleanup killed nothing, while the script still reported
    # success. That is killer560's "it still doesnt close out on freeze it seems", and it explains why the
    # earlier fixes to the watching logic changed nothing - they were watching an empty set.
    #
    # The testkit path stays the discriminator, so a game he is playing is never a candidate; fabric.dli.env=client
    # narrows it further to the gametest client rather than the Gradle daemon that launched it (fabric.addMods did
    # the same job but is absent from a run without -PmodUnderTest).
    Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'" -ErrorAction SilentlyContinue | Where-Object {
        $cl = $_.CommandLine
        $cl -and ($cl.Replace('\', '/') -like "*$marker*") -and ($cl -like "*fabric.dli.env=$kind*")
    }
}
function Get-TestClients { Get-TestJavas "client" }

# The client while the run is watched. Asking Windows for command lines costs half a CPU second a time, too much for a loop;
# a client this script started itself is known by its pid.
function Get-WatchedClient {
    if (-not $noDaemon) { return Get-TestClients }
    if ($clientDirect -and -not $proc.HasExited) { return [pscustomobject]@{ ProcessId = $proc.Id } }
}

# This checkout's dedicated test server (the GrimAC one TestServer starts as a child of the client JVM). Killing the
# client does not kill it: on Windows a child outlives its parent, so after a freeze kill or a deadline the server kept
# the port, and the next run in this checkout failed "Anticheat test server exited ... before it was ready" (FAILED TO
# BIND) or waited on GrimAC's datastore lease until the watcher shot the client (2026-10-26, 2026-10-27, 2026-11-01).
function Get-TestServers { Get-TestJavas "server" }

function Stop-TestServers([string]$why) {
    foreach ($s in Get-TestServers) {
        Write-Host "Killing $why test server (pid $($s.ProcessId))"
        Stop-Process -Id $s.ProcessId -Force -ErrorAction SilentlyContinue
    }
}

# goldfix-1104: the whole tree this run started, not just the processes found by command line. Ship 2's 26.2 round 1
# (gate-1104c, 2026-11-04) sat at the title screen for two hours under a 3600 s deadline: the client never ran a test
# and nothing ended it. Everything below gradlew.bat (wrapper, daemon, client, its GrimAC server) is found by parent pid
# (a dead parent's children keep its pid as their ParentProcessId) plus this checkout's clients and servers by command
# line, and each is ended with taskkill /F (no /T, see below). Never this script or anything above it.
function Get-RunTree([int]$rootPid) {
    $all = @(Get-CimInstance Win32_Process -OperationTimeoutSec 30 -ErrorAction SilentlyContinue)
    $kids = @{}
    foreach ($p in $all) {
        $pp = [int]$p.ParentProcessId
        if (-not $kids.ContainsKey($pp)) { $kids[$pp] = New-Object System.Collections.ArrayList }
        [void]$kids[$pp].Add($p)
    }
    $born = @{}
    foreach ($p in $all) { if ($p.CreationDate) { $born[[int]$p.ProcessId] = $p.CreationDate } }
    $seen = @{}
    $queue = New-Object System.Collections.Queue
    if ($rootPid -gt 0) { $queue.Enqueue($rootPid) }
    foreach ($c in @(Get-TestClients) + @(Get-TestServers)) { if ($c) { $queue.Enqueue([int]$c.ProcessId) } }
    while ($queue.Count -gt 0) {
        $id = [int]$queue.Dequeue()
        if ($seen.ContainsKey($id) -or $id -eq $PID) { continue }
        $seen[$id] = $true
        # A child must be younger than its parent: Windows keeps a dead parent's PID in ParentProcessId, and once that PID
        # is reused by a process in this tree, the orphans of the dead one (another run's Gradle daemon, its client) looked
        # like ours and were killed with it (2026-11-04: other agents' runs died "Gradle build daemon disappeared").
        if ($kids.ContainsKey($id)) { foreach ($k in $kids[$id]) {
            if ($born.ContainsKey($id) -and $k.CreationDate -and $k.CreationDate -lt $born[$id]) { continue }
            $queue.Enqueue([int]$k.ProcessId) } }
    }
    $names = @{}
    foreach ($p in $all) { $names[[int]$p.ProcessId] = $p.Name }
    return @($seen.Keys | Where-Object { $names.ContainsKey($_) } | ForEach-Object { [pscustomobject]@{ Id = $_; Name = $names[$_] } })
}

function Stop-RunTree([string]$why) {
    $tree = @(Get-RunTree $proc.Id)
    foreach ($t in $tree) {
        Write-Host "  killing $($t.Name) pid $($t.Id) ($why)"
        # No /T: taskkill's own tree walk trusts reused parent PIDs (see Get-RunTree); the tree is already listed.
        & taskkill.exe /PID $t.Id /F 2>&1 | Out-Null
    }
    Start-Sleep -Seconds 2
    $left = @(Get-RunTree $proc.Id | Where-Object { Get-Process -Id $_.Id -ErrorAction SilentlyContinue })
    foreach ($t in $left) { Stop-Process -Id $t.Id -Force -ErrorAction SilentlyContinue }
    Write-Host "  run tree ended: $($tree.Count) process(es), $($left.Count) needed a second kill"
}

# jcmd against a wedged JVM can block forever, and with it this whole watch loop (a suspect for gate-1104c's two hours):
# run it as its own process, wait 20 s at most, then kill it.
function Write-ThreadDump([string]$jcmd, [int]$clientPid) {
    $out = Join-Path $env:TEMP "tk-dump-$PID-$clientPid.txt"
    try {
        $j = Start-Process -FilePath $jcmd -ArgumentList @("$clientPid", "Thread.print") -NoNewWindow -PassThru -RedirectStandardOutput $out
        if (-not $j.WaitForExit(20000)) {
            Stop-Process -Id $j.Id -Force -ErrorAction SilentlyContinue
            Write-Host "  (jcmd did not answer in 20 s)"
        }
        if (Test-Path $out) { Get-Content -Path $out | ForEach-Object { Write-Host "  $_" } }
    } catch {
        Write-Host "  (no thread dump: $($_.Exception.Message))"
    } finally {
        Remove-Item -Path $out -Force -ErrorAction SilentlyContinue
    }
}

# Marks a hung run as a FAILED case in this run's summary.md, so a gate reading it (ship-smoke4.ps1: the 'totals' line
# and every FAIL row) reports the hang instead of NOT RUN or a stale PASS.
function Write-HungSummary([string]$why) {
    $dir = Join-Path $here "build/testkit-report"
    $sum = Join-Path $dir "summary.md"
    $row = "| hung | FAIL | 0 |  | $why |"
    try {
        if ((Test-Path $sum) -and (Get-Item $sum).LastWriteTime -ge $runStart) {
            Add-Content -Path $sum -Encoding utf8 -Value @("", $row)
        } else {
            New-Item -ItemType Directory -Force -Path $dir | Out-Null
            Set-Content -Path $sum -Encoding utf8 -Value @("# testkit run (hung)", "", "- totals: 0 passed, 1 failed (run hung)", "",
                "| case | result | s | | detail |", "|---|---|---|---|---|", $row)
        }
    } catch {
        Write-Host "  (could not write summary.md: $($_.Exception.Message))"
    }
}

# The newest client log, read from where the last poll stopped: a line from the gametest's test thread is progress.
# Supporters fetches, relay reconnects, item catalog and price refreshes keep printing while a client sits idle (a gate's
# client sat 3.5 h after its last PASS writing only those), so they are NOT progress.
$clientLog = Join-Path $here "build/run/clientGameTest/logs/latest.log"
$logPos = 0L
$logStamp = $null
function Test-NewProgress {
    if (-not (Test-Path $clientLog)) { return $false }
    $found = $false
    try {
        $fi = Get-Item $clientLog
        # A new client (deleteGameTestRunDir) starts a new file: read it from its start.
        if ($null -eq $logStamp -or $fi.CreationTime -ne $logStamp -or $fi.Length -lt $script:logPos) {
            $script:logStamp = $fi.CreationTime
            $script:logPos = 0L
        }
        if ($fi.Length -le $script:logPos) { return $false }
        $fs = [System.IO.File]::Open($clientLog, 'Open', 'Read', 'ReadWrite,Delete')
        try {
            [void]$fs.Seek($script:logPos, 'Begin')
            $sr = New-Object System.IO.StreamReader($fs)
            $text = $sr.ReadToEnd()
            $script:logPos = $fs.Position
        } finally {
            $fs.Close()
        }
        foreach ($line in $text -split "`n") {
            if ($line -match '\[Test thread/' -or $line -match '\(fabric-client-gametest-api-v1\)') { $found = $true; break }
        }
    } catch {}
    return $found
}

# Screen slots. killer560 (2026-10-07): "I really like how it is split into those 4 quadrants with one test in each
# quadrant so I can see all of them at once. If you are ever running more than 4 at once then resize them."
# Every run without an explicit -Window claims a slot file in one directory shared by every checkout and worktree
# (the file holds this script's pid; a dead pid's slot is free again). Up to 4 live runs use the screen's quarters
# by slot number; more than that, every live run moves to a grid that fits them all, and back as they end.
# The directory and the screen come from testkit.properties (windowSlotsDir, windowScreen).
$slotDir = $cfg.windowSlotsDir
$mySlot = -1
if ($Window -eq "" -or $Window -eq "auto") {
    $screen = Resolve-TestkitScreen $cfg.windowScreen
    if ($null -eq $screen) { $Window = "off" }
}

function Get-LiveSlots {
    $live = @()
    foreach ($f in Get-ChildItem -Path $slotDir -Filter "slot-*.txt" -ErrorAction SilentlyContinue) {
        $owner = 0
        try { $owner = [int]((Get-Content -Path $f.FullName -ErrorAction Stop | Select-Object -First 1)) } catch {}
        if ($owner -gt 0 -and (Get-Process -Id $owner -ErrorAction SilentlyContinue)) {
            $live += [int]($f.BaseName.Substring(5))
        }
    }
    return @($live | Sort-Object)
}

function Get-SlotTile([int]$slot) {
    $live = @(Get-LiveSlots)
    if ($live -notcontains $slot) { $live = @($live + $slot | Sort-Object) }
    $n = $live.Count
    if ($n -le 4 -and ($live | Measure-Object -Maximum).Maximum -lt 4) {
        $col = $slot % 2
        $row = [math]::Floor($slot / 2)
        $w = [int]($screen.W / 2)
        $h = [int]($screen.H / 2)
    } else {
        $cols = [int][math]::Ceiling([math]::Sqrt($n))
        $rows = [int][math]::Ceiling($n / $cols)
        $idx = [array]::IndexOf($live, $slot)
        $col = $idx % $cols
        $row = [math]::Floor($idx / $cols)
        $w = [int]($screen.W / $cols)
        $h = [int]($screen.H / $rows)
    }
    return "$($screen.X + $col * $w),$($screen.Y + $row * $h),$w,$h"
}

if ($Window -eq "" -or $Window -eq "auto") {
    New-Item -ItemType Directory -Force -Path $slotDir | Out-Null
    for ($i = 0; $i -lt 16 -and $mySlot -lt 0; $i++) {
        $f = "$slotDir/slot-$i.txt"
        if (Test-Path $f) {
            if (@(Get-LiveSlots) -contains $i) { continue }
            Remove-Item -Path $f -Force -ErrorAction SilentlyContinue
        }
        try {
            # CreateNew is atomic: two runs starting together cannot both take the same slot.
            $fs = [System.IO.File]::Open($f, 'CreateNew', 'Write')
            $bytes = [System.Text.Encoding]::ASCII.GetBytes("$PID")
            $fs.Write($bytes, 0, $bytes.Length)
            $fs.Close()
            $mySlot = $i
        } catch {}
    }
    if ($mySlot -ge 0) {
        $Window = Get-SlotTile $mySlot
        Write-Host "Window slot $mySlot -> $Window"
    } else {
        $Window = ""
    }
}

if ($mySlot -ge 0) { Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public class WinSlot {
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  public struct RECT { public int Left, Top, Right, Bottom; }
}
'@
}

# Keeps this run's client on its tile as other runs start and finish: compares the window's real rectangle with the
# tile this slot should have now, and moves it when they differ (no focus change, no raise).
function Sync-SlotWindow {
    if ($mySlot -lt 0) { return }
    $t = (Get-SlotTile $mySlot).Split(",") | ForEach-Object { [int]$_ }
    foreach ($c in Get-WatchedClient) {
        $p = Get-Process -Id $c.ProcessId -ErrorAction SilentlyContinue
        if (-not $p -or $p.MainWindowHandle -eq 0) { continue }
        $r = New-Object WinSlot+RECT
        [WinSlot]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
        if ([math]::Abs($r.Left - $t[0]) -gt 2 -or [math]::Abs($r.Top - $t[1]) -gt 2 -or
                [math]::Abs(($r.Right - $r.Left) - $t[2]) -gt 2 -or [math]::Abs(($r.Bottom - $r.Top) - $t[3]) -gt 2) {
            # HWND_BOTTOM, SWP_NOACTIVATE: the client goes behind whatever is open on the monitor, and takes no focus.
            # SWP_ASYNCWINDOWPOS (0x4000), goldfix-1104: a plain SetWindowPos sends the move to the window's own thread and
            # WAITS for it, so a hung client (render thread stuck) blocked this whole watch loop forever the first time
            # another run moved the tiles - no deadline, no freeze kill (a forced hang sat 22 min past its 2 min
            # watchdog until the backstop; the likely cause of gate-1104c's two-hour 26.2 hang).
            [WinSlot]::SetWindowPos($p.MainWindowHandle, [IntPtr]::new(1), $t[0], $t[1], $t[2], $t[3], 0x4010) | Out-Null
        }
    }
}

function Release-Slot {
    if ($mySlot -lt 0) { return }
    $f = "$slotDir/slot-$mySlot.txt"
    $owner = ""
    try { $owner = (Get-Content -Path $f -ErrorAction Stop | Select-Object -First 1) } catch {}
    if ($owner -eq "$PID") { Remove-Item -Path $f -Force -ErrorAction SilentlyContinue }
}

# Ends this checkout's clients and servers with one look for both.
function Stop-TestJavas([string]$why) {
    foreach ($p in Get-TestJavas) {
        $kind = if ($p.CommandLine -like '*fabric.dli.env=server*') { "server" } else { "client" }
        Write-Host "Killing $why test $kind (pid $($p.ProcessId))"
        Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue
    }
}

# Not $args - that is an automatic variable in PowerShell and assigning to it is a parse-time surprise.
$gradleArgs = @("runClientGameTest", "--console=plain")
if (-not $NoMod) { $gradleArgs += "-PmodUnderTest=$ModUnderTest" }
# Only passed when it is not the default (gradle.properties' 26.3).
if ($Minecraft -ne "26.3") { $gradleArgs += "-Pminecraft_version=$Minecraft" }
if ($Scenario -ne "") { $gradleArgs += "-Pscenario=$Scenario" }
if ($Suite -ne "") { $gradleArgs += "-Psuite=$Suite" }
if ($Port -gt 0) { $gradleArgs += "-Pport=$Port" }
if ($Window -ne "") { $gradleArgs += "-PtestWindow=$Window" }
if ($hidden) { $gradleArgs += "-PhiddenWindow=true" }
# Idle Gradle daemons exit after 10 min (memgate-1123: 10 idle daemons held 9.7 GB).
$gradleArgs += "-Dorg.gradle.daemon.idletimeout=600000"
$gradleArgs += $Extra
# KM_NODAEMON (tknodaemon-1201; default ON since testing-best-1215, KM_NODAEMON=0 turns it off): Gradle prepares the run as always, then writes the client's command line to a spec file
# instead of starting it (-PclientLaunchSpec, build.gradle) and exits; this script starts that java itself. The daemon is
# then idle during the run (the next run reuses it) instead of busy holding ~1.7 GB until the client exits.
$noDaemon = $env:KM_NODAEMON -ne "0"
$launchSpec = Join-Path $here "build/client-launch.json"
$clientDirect = $false
if ($noDaemon) { $gradleArgs += "-PclientLaunchSpec=$launchSpec" }

# One hash over the path, size and time of each of these files and of every file in these folders.
function Get-Listing([string[]]$paths) {
    $text = New-Object System.Text.StringBuilder
    foreach ($p in $paths) {
        $files = @([IO.FileInfo]$p)
        if ([IO.Directory]::Exists($p)) { $files = ([IO.DirectoryInfo]$p).EnumerateFiles("*", "AllDirectories") }
        foreach ($f in $files) {
            if ($f.Exists) { [void]$text.Append($f.FullName).Append("|").Append($f.Length).Append("|").Append($f.LastWriteTimeUtc.Ticks).Append("`n") }
        }
    }
    return [BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes($text.ToString())))
}

# Everything a prepared run stands on: what Gradle's part reads and (without -Inputs) what it left for client and server.
# Two equal stamps mean Gradle would find nothing to do differently.
function Get-RunStamp([switch]$Inputs) {
    [Environment]::CurrentDirectory = $here
    $s = [ordered]@{}
    $s["arguments"] = (@($Scenario, $Suite, $Port, $Minecraft, $NoMod, $hidden, $ModUnderTest, $env:JAVA_HOME) + $Extra +
        @($cfg.Keys | Where-Object { $_ -ne "Source" } | Sort-Object | ForEach-Object { $cfg[$_] })) -join "|"
    $s["mod jar"] = @($jarList | ForEach-Object { (Get-FileHash $_).Hash }) -join "|"
    $s["files named in -Extra"] = Get-Listing @($Extra | ForEach-Object { ($_ -replace '^[^=]*=', '') -split ',' } |
        Where-Object { $_ -and ([IO.File]::Exists($_) -or [IO.Directory]::Exists($_)) })
    $s["commit"] = [string](& git -C $here rev-parse HEAD)
    $s["changed files"] = @(& git -C $here -c core.quotePath=off --no-optional-locks status --porcelain -uall | ForEach-Object {
        $f = Join-Path $here ($_.Substring(3) -replace '^.* -> ', '').Trim('"')
        if ([IO.File]::Exists($f)) { "$_ $((Get-FileHash $f).Hash)" } else { $_ } }) -join "|"
    if ($Inputs) { return $s }
    # The class paths of client and server, out of the launch spec, the argument files it names and the server's own spec.
    $texts = @($launchSpec, "$here/build/testserver-launch.properties") + @(Get-ChildItem "$here/build/loom-cache/argFiles" -File | ForEach-Object { $_.FullName })
    $jars = @($texts | ForEach-Object { [regex]::Matches(([IO.File]::ReadAllText($_) -replace '\\\\', '\' -replace '\\:', ':'), '[A-Za-z]:\\[^;"\r\n]+?\.jar') } |
        ForEach-Object { $_.Value } | Sort-Object -Unique)
    $s["compiled classes"] = Get-Listing @("classes", "resources", "libs", "testmod", "timewarp" | ForEach-Object { "$here/build/$_" })
    $s["class path"] = Get-Listing $jars
    $s["run files"] = Get-Listing ($texts + @("$here/build/run/clientGameTest", "$here/build/testkit-fixtures", "$here/.gradle/loom-cache/launch.cfg"))
    $s["test server"] = Get-Listing @("mods", "eula.txt", "server.properties", "port-auto.txt", "port-pinned.txt", "config/GrimAC/config.yml" |
        ForEach-Object { "$here/run/testserver/$_" })
    $p = [int][regex]::Match([IO.File]::ReadAllText("$here/run/testserver/server.properties"), '(?m)^server-port=(\d+)').Groups[1].Value
    $s["taken ports"] = @([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
        Where-Object { @($p, ($p + 5), ($p + 6)) -contains $_.Port } | ForEach-Object { $_.Port }) -join ", "
    return $s
}
function Compare-RunStamp($was, $is) { return @($is.Keys | Where-Object { $was.$_ -cne $is[$_] }) -join ", " }

# What a preparation left serves one run, and only while nothing it stands on has changed.
$stampFile = Join-Path $here "build/prepared-run.json"
$ready = $false
if (Test-Path $stampFile) {
    $was = Get-Content -Raw -Encoding UTF8 -Path $stampFile | ConvertFrom-Json
    Remove-Item -Path $stampFile -Force
    if ($noDaemon -and -not $prepare) {
        $changed = Compare-RunStamp $was (Get-RunStamp)
        $ready = $changed -eq ""
        if (-not $ready) { Write-Host "Prepared run not used, changed since then: $changed" }
    }
}
if ($noDaemon -and -not $ready) { Remove-Item -Path $launchSpec -Force -ErrorAction SilentlyContinue }

# Anything left over from a previous run goes first, or it holds file handles the next run needs. A prepared run has none:
# the preparation looked, and any run after it would have used it up.
if (-not $prepare -and -not $ready) { Stop-TestJavas "a leftover" }

# Windows command-line quoting for one argument (CommandLineToArgvW rules).
function ConvertTo-CmdArg([string]$a) {
    if ($a -ne "" -and $a -notmatch '[\s"]') { return $a }
    return '"' + (($a -replace '(\\*)"', '$1$1\"') -replace '(\\+)$', '$1$1') + '"'
}

# Starts the client from Gradle's spec; from then on it is the process this script watches.
function Start-Client {
    $script:clientDirect = $true
    $spec = Get-Content -Raw -Encoding UTF8 -Path $launchSpec | ConvertFrom-Json
    foreach ($e in $spec.env.PSObject.Properties) { Set-Item -Path "env:$($e.Name)" -Value $e.Value }
    $cl = @($spec.commandLine)
    $argLine = (@($cl | Select-Object -Skip 1) | ForEach-Object { ConvertTo-CmdArg $_ }) -join ' '
    $script:proc = Start-Process -FilePath $cl[0] -ArgumentList $argLine -WorkingDirectory $spec.workingDir -PassThru -NoNewWindow
    $null = $script:proc.Handle
    Write-Host "Client started directly (pid $($script:proc.Id), no Gradle daemon held) $([int]((Get-Date) - $runStart).TotalSeconds) s after the run began"
}

# The no-daemon handoff: once Gradle has exited with a spec, start the client from it and watch that instead.
function Start-ClientFromSpec {
    if (-not $noDaemon -or $script:clientDirect -or -not $script:proc.HasExited) { return $false }
    if ($script:proc.ExitCode -ne 0 -or -not (Test-Path $launchSpec) -or (Get-Item $launchSpec).LastWriteTime -lt $runStart) { $script:clientDirect = $true; return $false }
    Start-Client
    return $true
}

# No ternary: this is Windows PowerShell 5.1, where ?: is a parser error.
$what = $Scenario
if ($Suite -ne "") { $what = "suite $Suite" }
if ($what -eq "") { $what = "all scenarios" }
$modLabel = "none (-NoMod)"
if ($modInfo) { $modLabel = (($infos | ForEach-Object { "$($_.Id) $($_.Version)" }) -join ", ") + " from $ModUnderTest" }
# Touches the handle at once: without it PowerShell 5.1 reports ExitCode as empty once the process has gone, and a caller
# (run-suite, parallel-suite) cannot tell a failed run from a passed one.
function Start-Gradle {
    $script:proc = Start-Process -FilePath "$here\gradlew.bat" -ArgumentList $gradleArgs -WorkingDirectory $here -PassThru -NoNewWindow
    $null = $script:proc.Handle
}

if ($prepare) {
    $why = ""
    if (-not $noDaemon -or -not $hidden) { $why = "only a run with a hidden window and without KM_NODAEMON=0 can be" }
    elseif (Get-TestJavas) { $why = "a run of this checkout is still up" }
    else {
        Write-Host "Preparing $what on Minecraft $Minecraft in $here (mod: $modLabel), no client yet"
        $before = Get-RunStamp -Inputs
        Start-Gradle
        if (-not $proc.WaitForExit(600000)) { Stop-RunTree "preparation"; $why = "Gradle took over 10 min" }
        elseif ($proc.ExitCode -ne 0 -or -not (Test-Path $launchSpec)) { $why = "Gradle failed" }
        else {
            $stamp = Get-RunStamp
            $why = Compare-RunStamp ([pscustomobject]$stamp) $before
            if ($why) { $why = "changed while Gradle ran: $why" }
            elseif (-not $stamp["commit"]) { $why = "this is no git checkout" }
            else { [IO.File]::WriteAllText($stampFile, ([pscustomobject]$stamp | ConvertTo-Json)) }
        }
    }
    if ($why) { Write-Host "Not prepared: $why"; exit 1 }
    Write-Host "Prepared in $([int]((Get-Date) - $runStart).TotalSeconds) s: the next run with these arguments starts its client at once"
    exit 0
}

Write-Host "Running $what on Minecraft $Minecraft with a $TimeoutSeconds s deadline in $here (mod: $modLabel)"
if ($ready) { Start-Client } else { Start-Gradle }

# A backstop outside this script: if this script itself gets stuck (a hung jcmd or WMI call), a hidden PowerShell ends
# the run's tree 3 minutes after the deadline. It is killed when this script ends on any path (Stop-Backstop).
$backstopFile = Join-Path $env:TEMP "tk-backstop-$PID.ps1"
$backstopBody = @'
param([int]$Root, [int]$Owner, [int]$Seconds, [string]$Marker, [long]$RootStart, [long]$OwnerStart)
# Windows reuses the pid of an ended process: only one with the start time noted at launch is still ours.
function Test-SameProcess([int]$Id, [long]$Start) {
    try { return (Get-Process -Id $Id -ErrorAction Stop).StartTime.ToFileTimeUtc() -eq $Start } catch { return $false }
}
Start-Sleep -Seconds $Seconds
if (-not (Test-SameProcess $Owner $OwnerStart)) { exit 0 }
$ids = New-Object System.Collections.ArrayList
if (Test-SameProcess $Root $RootStart) { [void]$ids.Add($Root) }
foreach ($p in @(Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)) {
    $cl = $p.CommandLine
    if ($cl -and $cl.Replace('\', '/') -like "*$Marker*" -and $cl -like '*fabric.dli.env=*') { [void]$ids.Add([int]$p.ProcessId) }
}
foreach ($i in $ids) { & taskkill.exe /PID $i /T /F 2>&1 | Out-Null }
'@
Set-Content -Path $backstopFile -Encoding utf8 -Value $backstopBody
# CreateNoWindow (not -WindowStyle Hidden, which still flashes a console for a moment; cmdwindows-1119)
$bsArgs = @("-NoProfile", "-ExecutionPolicy",
    "Bypass", "-File", "`"$backstopFile`"", "-Root", $proc.Id, "-Owner", $PID, "-Seconds", ($TimeoutSeconds + 180), "-Marker", "`"$marker`"",
    "-RootStart", $proc.StartTime.ToFileTimeUtc(), "-OwnerStart", (Get-Process -Id $PID).StartTime.ToFileTimeUtc())
$backstop = [System.Diagnostics.Process]::Start((New-Object System.Diagnostics.ProcessStartInfo -Property @{ FileName = 'powershell.exe'; Arguments = ($bsArgs -join ' '); UseShellExecute = $false; CreateNoWindow = $true }))
function Stop-Backstop {
    if ($backstop -and -not $backstop.HasExited) { Stop-Process -Id $backstop.Id -Force -ErrorAction SilentlyContinue }
    Remove-Item -Path $backstopFile -Force -ErrorAction SilentlyContinue
}

# Watch it WHILE it runs, not only at the deadline.
#
# killer560 (2026-09-28): "your sim server still doesnt close automatically whenever it gets stuck and
# frozen." Killing only on the deadline meant a client that froze thirty seconds in still sat on his screen
# for the remaining four minutes. Windows already knows when a window has stopped pumping its message queue -
# that is exactly what "(Not Responding)" in the title bar means - so this asks, and kills as soon as it has
# been true for long enough to not be a passing hitch.
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$hungPolls = 0
# TESTKIT_HUNG_SECONDS overrides it: the lockstep parks the render thread while the test thread waits for a scenario's
# test server to say Done, so on a machine at 100% CPU a server start of ~20 s reads as a frozen client and the run is
# killed (doc-fairy-1101, 2026-11-02, twice in one minute with ten clients up).
$hungLimit = 8          # 8 polls x 2 s = ~16 s unresponsive before it counts as frozen
if ($env:TESTKIT_HUNG_SECONDS) { $hungLimit = [Math]::Max(8, [int]($env:TESTKIT_HUNG_SECONDS / 2)) }
# TESTKIT_HUNG_POLLS raises it: on a loaded machine a menu-session server start keeps the render thread parked in
# the gametest API (the window reads Not Responding) for more than 16 s, and the client was killed mid-start (2026-11-01).
if ($env:TESTKIT_HUNG_POLLS) { $hungLimit = [int]$env:TESTKIT_HUNG_POLLS }
$killedHung = $false
$noProgress = $false
$lastProgress = $null   # set when the first client appears; before that only the deadline applies (Gradle compiling)
# starthang-1120: five lane runs sat at the title screen (gametest handoff lost, test thread never started) and each held
# its slot for the whole 20 min. A client that has not logged its first test line in TESTKIT_START_MINUTES (default 4; the
# slowest of 305 healthy boots took 104 s, median 31 s; 0 = off) is ended and the run launched once more; a second start
# stall (or one after the frozen-start retry) ends as hung, as before.
$startMinutes = 4
if ($env:TESTKIT_START_MINUTES) { $startMinutes = [double]$env:TESTKIT_START_MINUTES }
$seenProgress = $false
$clientSince = $null
$startStall = $false

# Loop while EITHER the launcher is alive OR a test client exists.
#
# Watching only $proc was wrong and is why a run still overran by minutes: gradlew.bat is a batch file, so
# Start-Process gives back the cmd.exe wrapping it, and that can exit while the Gradle daemon carries on with
# the client still to come. The loop then ended, found no client yet because it had not started, and left
# everything running - "automatic" cleanup that cleaned up nothing.
while (((Start-ClientFromSpec) -or -not $proc.HasExited -or (Get-WatchedClient)) -and (Get-Date) -lt $deadline) {
    if ($proc.HasExited) { Start-Sleep -Seconds 2 } else { [void]$proc.WaitForExit(2000) }
    Sync-SlotWindow
    $frozen = $false
    if ($ProgressMinutes -gt 0) {
        # The start clock runs from the client's appearance; an old latest.log (a previous run's, until deleteGameTestRunDir
        # clears it) is not this client's first test line.
        if ($null -eq $clientSince -and @(Get-WatchedClient).Count -gt 0) { $clientSince = Get-Date }
        if (Test-NewProgress) {
            $lastProgress = Get-Date
            if ($null -ne $clientSince -and (Get-Item $clientLog).CreationTime -ge $clientSince.AddSeconds(-5)) { $seenProgress = $true }
        }
        elseif ($null -eq $lastProgress -and @(Get-WatchedClient).Count -gt 0) { $lastProgress = Get-Date }
        if ($startMinutes -gt 0 -and -not $seenProgress -and $null -ne $clientSince -and ((Get-Date) - $clientSince).TotalMinutes -ge $startMinutes) {
            $startStall = $true
            break
        }
        if ($null -ne $lastProgress -and ((Get-Date) - $lastProgress).TotalMinutes -ge $ProgressMinutes) {
            $noProgress = $true
            break
        }
    }
    foreach ($c in Get-WatchedClient) {
        $p = Get-Process -Id $c.ProcessId -ErrorAction SilentlyContinue
        # Responding is only meaningful once there is a window to be unresponsive.
        if ($p -and $p.MainWindowHandle -ne 0 -and -not $p.Responding) { $frozen = $true }
    }
    if ($frozen) {
        $hungPolls++
        if ($hungPolls -eq 1) { Write-Host "Test client has stopped responding - watching it" }
        if ($hungPolls -ge $hungLimit) {
            Write-Host "Test client frozen for ~$($hungLimit * 2) s - closing it so it is not left on screen"
            # A thread dump first, so a freeze says where it stood (2026-10-26: 145 froze once on a sim leave under
            # load and nothing in its log said which thread was stuck). jcmd sits beside the client's own java.exe.
            foreach ($c in Get-TestClients) {
                try {
                    $exe = (Get-Process -Id $c.ProcessId -ErrorAction Stop).Path
                    $jcmd = Join-Path (Split-Path $exe) "jcmd.exe"
                    if (Test-Path $jcmd) {
                        Write-Host "THREAD DUMP of the frozen client (pid $($c.ProcessId)):"
                        Write-ThreadDump $jcmd $c.ProcessId
                        Write-Host "END THREAD DUMP"
                    }
                } catch {
                    Write-Host "  (no thread dump: $($_.Exception.Message))"
                }
            }
            Stop-RunTree "frozen"
            $killedHung = $true
            break
        }
    } else {
        $hungPolls = 0
    }
}

if ($killedHung) {
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
    Stop-TestServers "the frozen run's"
    Write-Host "FROZEN - the client was closed automatically"
    Stop-Backstop
    Release-Slot
    # lanedoctor-1115: 37 of 44 NOTRUN lane runs on 11-15 froze at STARTUP: the gametest test thread had used 0 ms of CPU
    # (parked in ThreadingImpl.enterPhase) while the render thread waited in postRunTasks, so no test ever began. A run whose
    # client log has no test-thread line yet is launched once more here, inside the same client slot, instead of the lane
    # rerunning it 20-40 minutes later.
    $started = (Test-Path $clientLog) -and (Select-String -Path $clientLog -Pattern '\[Test thread/' -Quiet)
    if (-not $started -and -not $env:TESTKIT_STARTUP_RETRY) {
        $env:TESTKIT_STARTUP_RETRY = "1"
        Write-Host "FROZEN before any test started: launching the run once more"
        & $PSCommandPath @PSBoundParameters
        exit $LASTEXITCODE
    }
    exit 3
}

if ($startStall -and -not $env:TESTKIT_STARTUP_RETRY) {
    Write-Host "start stall after $startMinutes min (no test line since the client appeared at $($clientSince.ToString('HH:mm:ss'))), relaunching once"
    Stop-RunTree "start stall"
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
    Stop-TestServers "the stalled run's"
    Stop-Backstop
    Release-Slot
    $env:TESTKIT_STARTUP_RETRY = "1"
    & $PSCommandPath @PSBoundParameters
    exit $LASTEXITCODE
}
if ($startStall) {
    Write-Host "start stall after $startMinutes min on the relaunch too: ending the run as hung"
    $noProgress = $true
}

if ($noProgress) {
    $stallMin = $ProgressMinutes
    if ($startStall) { $stallMin = $startMinutes }
    $why = "run hung: no test line in the client log for $stallMin min (since $($lastProgress.ToString('HH:mm:ss')))"
    Write-Host "HUNG - $why. Ending the whole run tree."
    foreach ($c in Get-TestClients) {
        try {
            $exe = (Get-Process -Id $c.ProcessId -ErrorAction Stop).Path
            $jcmd = Join-Path (Split-Path $exe) "jcmd.exe"
            if (Test-Path $jcmd) {
                Write-Host "THREAD DUMP of the hung client (pid $($c.ProcessId)):"
                Write-ThreadDump $jcmd $c.ProcessId
                Write-Host "END THREAD DUMP"
            }
        } catch {}
    }
    Stop-RunTree "no progress"
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
    Write-HungSummary $why
    Write-Host "FAILED hung - $why"
    Stop-Backstop
    Release-Slot
    exit 5
}

if ((Get-Date) -ge $deadline) {
    Write-Host "Deadline passed - the run is hung. Cleaning up so nothing is left on screen."
    Stop-RunTree "deadline"
    foreach ($p in Get-TestClients) {
        Write-Host "  killing test client pid $($p.ProcessId)"
        Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue
    }
    # And the Gradle daemon running this project. Killing only the client left Gradle waiting on a child that
    # was gone, which is how a run still ran for eight minutes against a four-minute deadline.
    Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" -ErrorAction SilentlyContinue | Where-Object {
        $_.CommandLine -and ($_.CommandLine.Replace('\', '/') -like "*$marker*")
    } | ForEach-Object {
        Write-Host "  killing gradle/java pid $($_.ProcessId)"
        Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue
    }
    Start-Sleep -Seconds 2
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
    Write-Host "TIMED OUT after $TimeoutSeconds s"
    Write-HungSummary "run hung: TIMED OUT after $TimeoutSeconds s"
    Stop-Backstop
    Release-Slot
    exit 2
}

# A run that finished normally can still leave a client or a server behind if the harness died badly.
Stop-TestJavas "an orphaned"
# A client started directly exits with its own code; Gradle turned any non-zero one into 1, and callers expect that.
$code = $proc.ExitCode
if ($clientDirect -and $code -ne 0) { $code = 1 }
Write-Host "Run finished with exit code $code"
Stop-Backstop
Release-Slot
exit $code
