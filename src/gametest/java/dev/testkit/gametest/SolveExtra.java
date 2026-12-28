package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * A {@code 93-solve-*} case's own settings and checks on top of {@link SimPuzzleSolveTests}' (see
 * {@link SimPuzzleRoundTests}). One instance per run.
 */
abstract class SolveExtra {

    String name = "";
    long mark;

    void begin(String name, long mark) {
        this.name = name;
        this.mark = mark;
    }

    /** Puts back what {@link #begin} set. Called when the case is over, also one that failed before its verdict. */
    void end() {
    }

    /** For what must be put back on the client thread. */
    void end(ClientGameTestContext ctx) {
        end();
    }

    /** Client thread, inside the room's configure, with the auto-puzzles and cheat-utils configs. */
    void configure(Object auto, Object cheat) {
    }

    /** Client-test thread, after the premise checks and right before the auto is switched on (2026-10-15). */
    void beforeAutoOn(ClientGameTestContext ctx) {
    }

    /** Every watched tick; {@code solvedAt} is -1 until the sim said solved, {@code container} a container was open. */
    void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
    }

    /** True when a chest window PACKET counts as the chest opening (Auto Close Chest ON never lets a screen show). */
    boolean countsWindowPackets() {
        return false;
    }

    /** True when the case needs the harness to leave a container window open (it closes one every tick as a player would). */
    boolean keepsWindows() {
        return false;
    }

    /** True when the case fails the room itself on purpose, so the sim marking it FAILED is not the verdict. */
    boolean failExpected() {
        return false;
    }

    /** True when the room's auto stays OFF for the whole run (the case plays the player's part itself). */
    boolean autoOff() {
        return false;
    }

    /** True when the run ends once {@link #satisfied} says so, solved or not (a reset with no auto to solve it). */
    boolean endsWhenSatisfied() {
        return false;
    }

    /** False while the case still waits for something after the solve (up to 20 s). */
    boolean satisfied() {
        return true;
    }

    /** Null on a pass, else what went wrong. */
    String verdict(ClientGameTestContext ctx, int solvedAt) {
        return null;
    }

    String summary() {
        return "";
    }
}
