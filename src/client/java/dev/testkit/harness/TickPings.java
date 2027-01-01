package dev.testkit.harness;

/** The newest hx {@code boss.pertickping} id the client handled: one id per server tick, so it dates the client by the
 *  server's own tick count. Render thread only. */
public final class TickPings {

    public static final int FIRST_ID = 1_000_000;
    public static int last;

    private TickPings() {
    }
}
