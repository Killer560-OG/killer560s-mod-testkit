# Test classes on a clock that skips the waiting

Most of a test client's life is waiting for game ticks: 58% of the client minutes of 2026-12-25 were `waitTicks`, at 50 ms a
tick, with every thread asleep for most of it. The classes listed in `src/client/resources/testkit-speed.txt` run on a clock
that goes on at once to the next tick or frame while the whole client only waits.

## How

- `WarpAgent` (`src/timewarp`, a Java agent) points the clock, sleep, park and schedule calls of the game, the mod, Fabric and the
  cases at `TimeWarp`. JDK and library code (sockets, thread pools) keeps the PC's time.
- While any Java thread computes, that clock goes at the PC's pace: a planner's search, a slow frame and a stall take as many
  ticks as they do without it. When all of them wait, and a frame or a server tick is among what they wait for, it jumps to
  the earliest of those moments.
- A pool thread that was handed a task counts as busy before the PC gives it its turn (`Handed`). Without that, a planner's
  answer came 2 to 20 ticks late on a full PC.
- At most 60 frames a second of that clock are drawn, three a tick.
- `Speed` turns it on when a listed class begins and off when it ends, or at once when the class starts the GrimAC server,
  which keeps the PC's time.
- The log says `[speed] <class>: 90.0 s of ticks in 33.1 s, busy: <thread> <seconds>, ...`. The names are the threads that
  held the clock at the PC's pace longest. For Java a thread inside a native call runs, also when it only waits there: the
  JDK calls that wait for the network or another process are listed in `TimeWarp.AWAY`, the JVM's own threads in `OUTSIDE`.
  One of those missing holds the clock for good (`x1.00`): the first client run had `VirtualThread-unblocker` on top.
  `ForkJoinPool-worker` on top is a virtual thread in such a call, whose own stack cannot be seen: it needs a real thread, as
  `WarpAgent` asks the JDK for its HttpClient. 1225-logic-idle-clock prints what runs when the clock does not skip.

## Switch

- `speed=` with any value but 1 in `testkit.local.properties` (the main checkout's counts for every checkout; it says 3, from an
  older clock) or `TESTKIT_SPEED=skip` for one run. `speed=1`, the default, starts the client without the agent: nothing at
  all is different.
- `-PclientJvmArgs=-Dtestkit.speedClasses=SimMapTests,SimBossTests` runs those classes on it whatever the list says (`*`: all), to
  try one.

## What may go on the list

Only a class whose cases gave the same verdicts and the same measured ticks on the same jar with and without it, three runs
each. Never one that:

- joins the GrimAC server or judges packet timing,
- measures frames, milliseconds or the PC (`95-perf`, `95-mixin`, `95-fps`, `1223-logic-idle-speed`),
- waits for the real network or another process with a limit of its own (`LogicSuite`: its limits would run out early).

`1225-logic-idle-clock` watches the clock itself: ticks take less of the PC's time, a search and a stall take as much as they
do. When a case fails with the clock and passes at `speed=1`, take its class off the list.
