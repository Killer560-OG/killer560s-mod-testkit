# Unit checks of tools/deadline.ps1:  powershell -NoProfile -File tools/deadline-test.ps1
. (Join-Path $PSScriptRoot "deadline.ps1")
$file = Join-Path $env:TEMP "tk-deadline-test-$PID.json"
'{"1001-sim-a": 100, "1001-sim-ab": 50.5, "1002-sim-long": 900, "200-menu-session": 23, "1003-sim-huge": 90000}' | Set-Content -Encoding ascii $file
$bad = 0
function Assert-Deadline([string]$scen, [string]$f, [int]$want) {
    $got = (Get-DerivedDeadline $scen $f).Seconds
    if ($got -ne $want) { Write-Host "FAIL '$scen': $got, want $want"; $script:bad++ }
}
Assert-Deadline "1001-sim-ab" $file 281              # 2 x 50.5 + 180
Assert-Deadline "1001-sim-a" $file 481               # a substring takes both cases
Assert-Deadline "1001-sim-a,1001-sim-ab" $file 481   # a case counts once
Assert-Deadline "smoke" $file 360                    # untimed: 90 s
Assert-Deadline "1009-logic-x" $file 240             # floor
Assert-Deadline "200-menu-session:,1002-sim-long" $file 2026
Assert-Deadline "200-menu-session" $file 3780        # the whole session
Assert-Deadline "1003-sim-huge" $file 14400          # cap
Assert-Deadline "1002-sim-long" "" 360               # no times file
Assert-Deadline "1002-sim-long" "C:/no/such.json" 360
Remove-Item -LiteralPath $file -Force
if ($bad) { exit 1 }
Write-Host "deadline tests OK"
