# The deadline run-scenario.ps1 uses when the caller gives none: twice the known time of the listed cases plus start-up,
# never under 240 s. A fixed 240 s killed good runs of longer lists.

# Seconds for a case never timed (run-sharded's figures).
function Get-UnknownCaseSeconds([string]$name) {
    if ($name -match '-ui-') { return 20 }
    if ($name -match '-logic-') { return 5 }
    if ($name -match '-solve-') { return 70 }
    return 90
}

# $secsFile: JSON {case name: seconds}, may be "" or missing. A part selects like the scenario filter does: every case
# whose name holds it. "x-session:" is the session's setup; a bare "x-session" runs the whole session (1800 s).
function Get-DerivedDeadline([string]$scenario, [string]$secsFile) {
    $known = @{}
    if ($secsFile -and (Test-Path -LiteralPath $secsFile)) {
        try {
            $o = [IO.File]::ReadAllText($secsFile) | ConvertFrom-Json
            foreach ($p in $o.PSObject.Properties) { $known[$p.Name] = [double]$p.Value }
        } catch { Write-Host "Case times in $secsFile cannot be read: $($_.Exception.Message)" }
    }
    $counted = @{}
    $total = 0.0
    $untimed = 0
    foreach ($part in @($scenario -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })) {
        $setup = $part.EndsWith(':')
        $name = $part.TrimEnd(':')
        if ($name.EndsWith('-session')) {
            if (-not $setup) { $total += 1800; $untimed++ }
            elseif ($known.ContainsKey($name)) { $total += $known[$name] }
            else { $total += 30 }
            continue
        }
        $hits = @($known.Keys | Where-Object { $_.Contains($name) })
        if ($hits.Count -eq 0) { $total += (Get-UnknownCaseSeconds $name); $untimed++; continue }
        foreach ($h in $hits) {
            if (-not $counted.ContainsKey($h)) { $counted[$h] = $true; $total += $known[$h] }
        }
    }
    $seconds = [int][Math]::Min(14400, [Math]::Max(240, [Math]::Ceiling(2 * $total + 180)))
    return [pscustomobject]@{ Seconds = $seconds; CaseSeconds = [int]$total; Timed = $counted.Count; Untimed = $untimed }
}
