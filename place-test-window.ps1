# Moves the gametest client's window onto a chosen monitor, so a test run does not pop up over whatever
# the person is actually playing on their main monitor.
#
# build.gradle runs it before runClientGameTest and WAITS for this first process, which closes leftover clients,
# starts the real mover (-Detached) and returns. The mover must not stay a child of Java's pipes: conhost --headless
# ends every program in its console as soon as its input pipe closes, and Java closes it whenever it collects the
# unread Process object, so the mover used to die at a random moment before the window existed.
#
# It identifies the right window by the PROCESS COMMAND LINE containing this project's directory, not by
# window title: the title is the same "Minecraft*" as any other instance, and moving the wrong one would
# drag a real game off-screen.
#
# With -X/-Y/-Width/-Height (run-scenario.ps1 passes its own slot's tile) it moves the window there once and exits.
# Without them it claims a screen slot like run-scenario.ps1 does, keeps the client on that slot's tile, and frees it
# when the client is gone.
param(
  [int]$X = 0,
  [int]$Y = 0,
  [int]$Width = 0,
  [int]$Height = 0,
  # build.gradle passes this checkout's root; it is anchored with a TRAILING SLASH below. The old default, the
  # bare word 'killer560s-mod-testkit', matched every sibling checkout too, so starting a run in one checkout
  # "cleared the leftover client" of another one mid-run and moved its window (pzB moved pzA's pid 54312,
  # 2026-10-04).
  [string]$Marker = '',
  [int]$TimeoutSeconds = 180,
  [switch]$Detached
)

if ($Marker -eq '') { $Marker = $PSScriptRoot }
$Marker = $Marker.Replace('\', '/').TrimEnd('/') + '/'
function Get-OurClients {
  # Slashes normalized (the client's command line carries backslash paths), the marker anchored by its trailing
  # slash, and only the gametest client itself, never a Gradle daemon.
  Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" | Where-Object {
    $_.CommandLine -and ($_.CommandLine.Replace('\', '/') -like ("*" + $Marker + "*")) -and ($_.CommandLine -like '*fabric.dli.env=client*')
  }
}

# Logged to a file, because this has no console - and "the placer ran" is not the same claim as "the window moved".
$build = Join-Path $PSScriptRoot 'build'
$log = Join-Path $build 'place-test-window.log'
New-Item -ItemType Directory -Force -Path $build | Out-Null
function Say($m) { Add-Content -Path $log -Value ((Get-Date -Format 'HH:mm:ss') + '  ' + $m) }

if (-not $Detached) {
  # A gametest client that outlived its gradle invocation keeps the run directory's jars open, and the NEXT run then
  # dies in deleteGameTestRunDir with an IOException that looks nothing like its real cause. Done here, while Gradle
  # still waits, so this run's own client cannot exist yet.
  foreach ($x in Get-OurClients) {
    try { Stop-Process -Id $x.ProcessId -Force -ErrorAction Stop; Say ("closed a leftover client, pid " + $x.ProcessId) } catch {}
  }
  $psi = New-Object Diagnostics.ProcessStartInfo
  $psi.FileName = (Get-Process -Id $PID).Path
  $psi.Arguments = "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Detached -X $X -Y $Y -Width $Width -Height $Height -Marker `"$($Marker.TrimEnd('/'))`" -TimeoutSeconds $TimeoutSeconds"
  $psi.UseShellExecute = $false
  $psi.CreateNoWindow = $true
  [void][Diagnostics.Process]::Start($psi)
  exit 0
}

. (Join-Path $PSScriptRoot 'tools/testkit-config.ps1')
. (Join-Path $PSScriptRoot 'tools/window-slots.ps1')

$slot = -1
$slotDir = ''
# A later run of this checkout takes over: an older mover sees another pid here and leaves.
$ownerFile = Join-Path $build 'test-window.owner'
Set-Content -Path $ownerFile -Value $PID
try {
  if ($Width -gt 0 -and $Height -gt 0) {
    $tile = "$X,$Y,$Width,$Height"
  } else {
    $cfg = Get-TestkitConfig $PSScriptRoot
    $screen = Resolve-TestkitScreen $cfg.windowScreen
    if ($null -eq $screen) { exit 0 }   # windowScreen=off
    if ($screen.From -ne 'configured') { Say ("screen: " + $screen.From) }
    if ($screen.Hidden) { Set-Content -Path (Join-Path $build 'test-window.rect') -Value 'hidden'; exit 0 }
    $slotDir = $cfg.windowSlotsDir
    $slot = Request-Slot $slotDir
    if ($slot -ge 0) {
      $tile = Get-SlotTile $slotDir $slot $screen
      Say ("claimed window slot " + $slot)
    } else {
      $tile = "$($screen.X),$($screen.Y),$($screen.W),$($screen.H)"
    }
  }
  # The client reads this as it creates its window (MixinPlacedWindow), long after this line runs.
  Set-Content -Path (Join-Path $build 'test-window.rect') -Value $tile
  Say ("watching for a window with marker '" + $Marker + "' -> " + $tile)

  $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
  $client = $null
  while (-not $client -and (Get-Date) -lt $deadline) {
    foreach ($c in Get-OurClients) {
      $p = Get-Process -Id $c.ProcessId -ErrorAction SilentlyContinue
      if ($p -and $p.MainWindowHandle -ne 0) { $client = $p; break }
    }
    if (-not $client) { Start-Sleep -Milliseconds 500 }
    if ((Get-Content -Path $ownerFile -ErrorAction SilentlyContinue) -ne "$PID") { exit 0 }
  }
  if (-not $client) { Say "gametest window never appeared within the timeout - nothing moved"; exit 0 }

  $h = $client.MainWindowHandle
  Say ("found pid " + $client.Id + " at " + (@(Get-WindowBox $h) -join ','))
  $problem = Move-TestWindow $h ([int[]]$tile.Split(','))
  if ($problem) { Say $problem }
  Say ("borderless: moved pid " + $client.Id + " to " + (@(Get-WindowBox $h) -join ','))

  # Only a run that owns a slot stays: it follows the tiles as other runs come and go.
  while ($slot -ge 0 -and -not $client.HasExited) {
    Start-Sleep -Seconds 2
    $client.Refresh()
    if ($client.HasExited -or $client.MainWindowHandle -eq 0) { continue }
    $t = [int[]](Get-SlotTile $slotDir $slot $screen).Split(',')
    if (Test-WindowAt $client.MainWindowHandle $t) { continue }
    $problem = Move-TestWindow $client.MainWindowHandle $t
    Say ($(if ($problem) { $problem } else { "moved to " + ($t -join ',') }))
  }
} catch {
  Say ("mover failed: " + $_)
} finally {
  if ($slot -ge 0) { Clear-Slot $slotDir $slot; Say ("freed window slot " + $slot) }
}
