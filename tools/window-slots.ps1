# Screen slots and test window moves, shared by run-scenario.ps1 and place-test-window.ps1 (dot-source it).
# A slot file (in windowSlotsDir, shared by every checkout) holds its owner's pid; a dead pid's slot is free again.
# Up to 4 live runs use the screen's quarters by slot number; more than that, every run takes a cell of a grid that fits them all.

Add-Type -AssemblyName System.Windows.Forms
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public class WinSlot {
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr h, int i);
  [DllImport("user32.dll")] public static extern int SetWindowLong(IntPtr h, int i, int v);
  [DllImport("user32.dll")] public static extern bool IsHungAppWindow(IntPtr h);
  public struct RECT { public int Left, Top, Right, Bottom; }
}
'@

function Get-LiveSlots([string]$dir) {
    $live = @()
    foreach ($f in Get-ChildItem -Path $dir -Filter "slot-*.txt" -ErrorAction SilentlyContinue) {
        $owner = 0
        try { $owner = [int]((Get-Content -Path $f.FullName -ErrorAction Stop | Select-Object -First 1)) } catch {}
        if ($owner -gt 0 -and (Get-Process -Id $owner -ErrorAction SilentlyContinue)) {
            $live += [int]($f.BaseName.Substring(5))
        }
    }
    return @($live | Sort-Object)
}

# Claims the first free slot for this process; -1 when all 16 are taken.
function Request-Slot([string]$dir) {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    for ($i = 0; $i -lt 16; $i++) {
        $f = "$dir/slot-$i.txt"
        if (Test-Path $f) {
            if (@(Get-LiveSlots $dir) -contains $i) { continue }
            Remove-Item -Path $f -Force -ErrorAction SilentlyContinue
        }
        try {
            # CreateNew is atomic: two runs starting together cannot both take the same slot.
            $fs = [System.IO.File]::Open($f, 'CreateNew', 'Write')
            $bytes = [System.Text.Encoding]::ASCII.GetBytes("$PID")
            $fs.Write($bytes, 0, $bytes.Length)
            $fs.Close()
            return $i
        } catch {}
    }
    return -1
}

function Clear-Slot([string]$dir, [int]$slot) {
    if ($slot -lt 0) { return }
    $f = "$dir/slot-$slot.txt"
    $owner = ""
    try { $owner = (Get-Content -Path $f -ErrorAction Stop | Select-Object -First 1) } catch {}
    if ($owner -eq "$PID") { Remove-Item -Path $f -Force -ErrorAction SilentlyContinue }
}

function Get-SlotTile([string]$dir, [int]$slot, $screen) {
    $live = @(Get-LiveSlots $dir)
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

function Get-WindowBox([IntPtr]$h) {
    $r = New-Object WinSlot+RECT
    [void][WinSlot]::GetWindowRect($h, [ref]$r)
    return @($r.Left, $r.Top, ($r.Right - $r.Left), ($r.Bottom - $r.Top))
}

function Test-WindowAt([IntPtr]$h, [int[]]$t) {
    $b = @(Get-WindowBox $h)
    for ($i = 0; $i -lt 4; $i++) { if ([math]::Abs($b[$i] - $t[$i]) -gt 2) { return $false } }
    return $true
}

function Test-OnPrimary([int[]]$box) {
    $c = New-Object System.Drawing.Point(($box[0] + [int]($box[2] / 2)), ($box[1] + [int]($box[3] / 2)))
    return [System.Windows.Forms.Screen]::PrimaryScreen.Bounds.Contains($c)
}

# Moves a test client's window to x,y,w,h: borderless, behind everything, never activated. Every call that reaches the
# window is async or skipped while it is hung, because a synchronous one waits on the client's own thread (goldfix-1104).
# Returns $null, or what to log when a window wanted elsewhere is still on the primary monitor after one retry.
function Move-TestWindow([IntPtr]$h, [int[]]$t) {
    # GWL_STYLE -16; WS_CAPTION | WS_THICKFRAME | WS_SYSMENU
    $style = [WinSlot]::GetWindowLong($h, -16)
    if (($style -band 0x00CC0000) -and -not [WinSlot]::IsHungAppWindow($h)) {
        [void][WinSlot]::SetWindowLong($h, -16, ($style -band (-bnot 0x00CC0000)))
    }
    foreach ($try in 1, 2) {
        # HWND_BOTTOM; SWP_NOACTIVATE 0x10 | SWP_FRAMECHANGED 0x20 | SWP_ASYNCWINDOWPOS 0x4000
        [void][WinSlot]::SetWindowPos($h, [IntPtr]::new(1), $t[0], $t[1], $t[2], $t[3], 0x4030)
        Start-Sleep -Milliseconds 500
        $box = @(Get-WindowBox $h)
        if ((Test-OnPrimary $t) -or -not (Test-OnPrimary $box)) { return $null }
    }
    return "window is still on the primary monitor at $($box -join ',') (wanted $($t -join ','))"
}
