# Reusing one test client for several runs

`run-chain.ps1` runs a list of filters one after another, each with a report of its own. With `KM_REUSE_CLIENT=1` (off by
default) they share one client, put back to a fresh client's state between runs. The code is
`src/client/java/dev/testkit/harness/ClientChain.java`; without the variable `TESTKIT_CHAIN`, which only the script sets, it
does nothing.

```powershell
$env:KM_REUSE_CLIENT = "1"
./run-chain.ps1 -Scenario '200-menu-session:,226-menu;200-menu-session:,2783-menu;100-hx-session:,1102-hx-goldor-tick' `
    -ModUnderTest C:/kmtest/jars/<job>/cheat.jar -Minutes 6
```

`-Minutes` is for one run. Results are in `build/chain`: `<n>/report/summary.md` and `cases/` for run n, `<n>/result.json`,
`client-<m>.log` for each client and one line a run in `summary.txt`. The exit code is 0 only when every run passed.
`build/testkit-report/summary.md` is removed at the end, so nothing takes the last run's report for the whole chain's.

## What a client start costs

From the 195 lane runs and 189 worker runs of 2026-12-15 to 12-22:

| part of a lane run | share of the client's life | typical |
| --- | --- | --- |
| cases | 68% | |
| dedicated server starts | 13% | 18 s each, 445 of them |
| JVM boot to the first test line | 11% | 28 s (54 s on a loaded PC) |
| joins | 5% | 7 s each |
| positive controls | 3% | 6 s each |

Before the JVM the script and Gradle take another 17 s. So a run that reuses a client saves about 45 s, and one of the
4 to 9 GB dips in free RAM that come with a boot. The server is not reused: a run's cases must not see another run's world.

Where that adds up:

- Repeats of one case, or many short filters, on one jar. Two jobs of 12-22 did 37 and 38 such runs, with 15 and 18 minutes
  of boots each.
- Not a worker's usual run. Only 38 of the 189 had the same checkout and the same jar as the run before, and 22 of those
  came within ten minutes: 15 minutes saved in a week. A client kept alive in the hope of the next run would have held 3 GB and
  a slot after each of the 189.
- Not different cases that can go into ONE filter. They share a client already, and a server too where a session allows
  it. A chain gives what one filter cannot: separate reports, the same case twice, a reset between runs, and a hang that
  loses one run and not the rest.

## What is put back between two runs

1. Settings. The first time a test class is about to run, the client has every config class of the mod
   (`BlankProfile.configClassNames`) save itself and keeps those bytes. After a run it writes them back and has the mod load them
   (`ProfileManager.reloadAllConfigs`), the way a profile switch does. All of the files are written, not only the few a fresh client
   has, because a config class whose file is missing may leave memory as it is. One such load comes before the first run, because
   some classes do something on their first one only (built-in AP3 routes, the cringe lines file, a mark on a setting that was
   carried over). When the mod renames one of the two methods, every run gets a client of its own and `summary.txt` says
   `no fresh state was kept: ...`.
2. Files. `config/` and `killer560smod-shared/` are put back to what a fresh client has, extra files deleted.
3. System properties that start with `killer560` or `testkit.`: the mod's test hooks and the harness's switches.
4. The harness: verdict, report rows, coverage, mod gate, and through `ClientChain.onReset` what a class outside the harness
   package keeps for a run (`TestServer`). A new per-run static needs a line there. A flag that says "my event listener is registered"
   must not be reset: the listener is still there.
5. The title screen, then a garbage collection.

## How a dirty client is noticed

The client ends, and the script starts the next filter in a new one, when

- a case failed (whatever broke it may still be there),
- the settings, written out again after the reset, differ from the fresh client's in any byte,
- a record file changed: the mod may hold the record in memory, where no file reset reaches it,
- a server the run started is still alive,
- the heap is over 60% full after the collection, or there are over 60 more threads than at the start,
- it has done 10 runs or is an hour old,
- the reset itself threw.

A run that FAILS in a client it shares says nothing about the mod yet: it is repeated once in a client of its own, a plain fresh
one, and only that result counts (the first try stays in `<n>-shared/`). Filters that need JVM flags of their own or a client nothing has run in (`95-perf`, `95-mixin`, `00-smoke`,
`65-smoke`, boot) always get their own.

What this cannot see is a run that PASSES because of something an earlier run left in memory outside the settings, the records and
the hooks, such as a cache or a listener. So a used client's pass is fine for repeats and for sorting out which case
breaks, while the run that proves a change is done in a fresh client, as the nightly's are.

## How the client-slot gate counts it

One ticket for one client and the summed minutes covers the whole chain. There is never more than one client, never an idle
one, and a replacement starts only after the old one is gone. Since version 7 the gate remembers a run's client by pid, keeps
the run's place for 2 minutes after that client is gone, and gives the place to the next client that shows up. A replacement
takes 10 to 60 seconds, so the gate needs nothing new for a chain.

Keep a chain with GrimAC's experimental checks under about 9 minutes in all: a client session longer than that often draws
`NegativeTimer*` from the harness itself (LESSONS-RUNNING.md).

## Not built, and why

- A client that waits for the next run. See the 22 of 189 above: it costs RAM and a slot for nearly nothing.
- Reuse across jars or checkouts. Classes cannot be unloaded safely, and one run per checkout is what keeps the ports and
  worlds apart.
- One server for several runs. It would save more (18 s of start and 7 s of join each), but the world, GrimAC's state and the
  player file would all need a reset that can be checked the way the settings are. The cases that can share a server already do,
  through a session.
