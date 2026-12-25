# Test classes on a faster clock

Most of a test client's life is waiting for game ticks: 44% of 805 client minutes on 2026-12-24 were `waitTicks`, at 50 ms
a tick. With `speed=3` the classes listed in `src/client/resources/testkit-speed.txt` run on a clock three times as fast.

## How

- `WarpAgent` (`src/timewarp`, a Java agent) points the clock, sleep, park and schedule calls of the game, the mod, Fabric and the
  cases at `TimeWarp`. Ticks, cooldowns, timeouts and elapsed-time checks therefore all move together: for the code it is an
  ordinary client, with an integrated server beside it, on a PC a third as fast. JDK and library code (sockets, thread pools)
  keeps the PC's time.
- The clock runs ahead for one game tick at a time, then at the PC's pace until the next tick begins. So a PC that cannot do 60
  ticks a second gives a slower client, not a failed case, and a 200 ms stall is not 600 ms inside.
- At most 60 frames a second of that clock are drawn, three a tick.
- `Speed` turns it on when a listed class begins and off when it ends, or at once when the class starts the GrimAC server, which
  keeps the PC's time.
- The log says `[speed] <class>: 90.0 s of ticks in 33.1 s`.

## Switch

- `speed=3` in `testkit.local.properties` (the main checkout's counts for every checkout) or `TESTKIT_SPEED=3` for one run.
  `speed=1`, the default, starts the client without the agent: nothing at all is different.
- `-PclientJvmArgs=-Dtestkit.speedClasses=SimMapTests,LogicSuite` runs those classes fast whatever the list says (`*`: all), to try one.

## What may go on the list

Only a class whose cases gave the same result on the same jar at both speeds. Never one that:

- joins the GrimAC server or judges packet timing,
- measures frames, milliseconds or the PC (`95-perf`, `95-mixin`, `95-fps`),
- quotes or checks a real time (sim timing cases, section times), or waits for the real network or another process.

When a fast case fails and the same case at `speed=1` passes, take its class off the list.
