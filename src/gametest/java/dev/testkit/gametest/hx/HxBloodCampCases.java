package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Mod branch bloodcamp-1015 (killer560, 2026-10-15): Auto Blood Camp's Trigger Bot and Aura, on the real dedicated
 * server with GrimAC (every case must be clean). A Watcher's skull stand and a blood mob's skull stand stand on the Hx
 * platform, the mob's move packets sent on server ticks the case knows (the way 792 does it), and a husk on the
 * predicted landing spot is the mob that "spawns" there. The player stands at (-419.5, 151, -419.5), room tile (-7, -7)
 * of the dungeon grid (centers at -185 + 32n); the Watcher goes in the same tile unless a case says otherwise.
 *
 * <ul>
 *   <li>177 Trigger Offset: the first click goes exactly -offset ticks after the kill timer (the tick the box turns
 *   green), for -1 (the default), 0, +2 and -5; at -1 the attack reaches the server after the countdown's end.</li>
 *   <li>178 Blood Room only: with the Watcher one room tile over, neither the Trigger Bot nor the Aura acts (no
 *   click, no turn); back in his tile, the same trip is clicked.</li>
 *   <li>179 Aim height: the Aura aims at the husk's upper chest (and 1.5 above an empty landing spot), never the feet,
 *   and its body look ends on that point.</li>
 *   <li>180 Human turn: a 70 degree turn waits a reaction time, takes several ticks, never moves more than 26 yaw / 16
 *   pitch a tick, and every tick's change is a whole number of mouse counts at his sensitivity.</li>
 *   <li>181 Mouse takes over: a mouse movement mid-turn stops the Aura (it stays where the mouse put it); in Freecam
 *   Mode the camera is handed straight back with the body under it.</li>
 *   <li>182 Miss retry: a husk that takes no damage (invulnerable) is clicked again after the hit window; a husk that
 *   is hurt is clicked once.</li>
 *   <li>183 Freecam Mode: while the Aura turns the body, the camera stays where it was; once the mob is hit the body
 *   turns back under the camera and the camera is released.</li>
 * </ul>
 * Legit jar: no Trigger Bot or Aura exists, so each case checks nothing was clicked or turned.
 */
final class HxBloodCampCases {

    private static final String BC_CFG = "bloodcamp.BloodCampConfig";
    private static final String BC = "bloodcamp.BloodCampFeature";
    private static final String VF = "util.ViewFreeze";
    private static final double PX = -419.5;
    private static final double PZ = -419.5;
    /** Tile -7 (round((-424.5 + 185) / 32) = -7, his), and within Blood Camp's 20 blocks of a first-wave trip's start. */
    private static final double[] WATCHER_IN = {-424.5, 151, -412.5};
    /** Tile -8 along x: round((-430.5 + 185) / 32) = -8, his is -7. */
    private static final double[] WATCHER_OUT = {-430.5, 151, -412.5};

    private HxBloodCampCases() {
    }

    static void register(Session s) {
        s.test("177-hx-bloodcamp-offset", HxBloodCampCases::offset);
        s.test("178-hx-bloodcamp-room", HxBloodCampCases::room);
        s.test("1229-hx-bloodcamp-off", HxBloodCampCases::campOff);
        s.test("179-hx-bloodcamp-aim-height", HxBloodCampCases::aimHeight);
        s.test("180-hx-bloodcamp-human-turn", HxBloodCampCases::humanTurn);
        s.test("181-hx-bloodcamp-mouse", HxBloodCampCases::mouse);
        s.test("182-hx-bloodcamp-miss-retry", HxBloodCampCases::missRetry);
        s.test("183-hx-bloodcamp-freecam", HxBloodCampCases::freecam);
        // bloodcamp-2-1015: walls, mobs already on the floor, attack speed, Never Miss.
        s.test("184-hx-bloodcamp-walls", HxBloodCampCases::walls);
        s.test("185-hx-bloodcamp-floor-mobs", HxBloodCampCases::floorMobs);
        s.test("186-hx-bloodcamp-attack-speed", HxBloodCampCases::attackSpeed);
        s.test("187-hx-bloodcamp-never-miss", HxBloodCampCases::neverMiss);
        // bloodcamp-3-1015: any range with whatever he holds, and human clicks between the hits.
        s.test("188-hx-bloodcamp-ranged", HxBloodCampCases::ranged);
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.USE_KEY, dev.testkit.gametest.SameTick.Act.SWAP}) {
            s.test("1109-bloodcamp-outside-fire" + (a == dev.testkit.gametest.SameTick.Act.USE ? "" : "-" + a.name().toLowerCase(Locale.ROOT)),
                    c -> outsideFire(c, a));
        }
        s.test("189-hx-bloodcamp-human-clicks", HxBloodCampCases::humanClicks);
        // bloodcamp-4-1015: Blood Mob ESP, blood mobs only, a clear line of fire.
        s.test("190-hx-bloodcamp-blood-esp", HxBloodCampCases::bloodEsp);
        s.test("191-hx-bloodcamp-only-blood-mobs", HxBloodCampCases::onlyBloodMobs);
        s.test("192-hx-bloodcamp-line-of-fire", HxBloodCampCases::lineOfFire);
        // bloodcamp-5-1015: blood mobs recognized by their Hypixel name tags.
        s.test("193-hx-bloodcamp-named-blood-mobs", HxBloodCampCases::namedBloodMobs);
        // bloodhl-1130: a Livid that walks out of the room stays highlighted, a mob of another room never is.
        s.test("1130-bloodcamp-livid-outside", HxBloodCampCases::lividOutside);
        // blood-ap3-1018 (doc item 19): the map calling his Blood Room something else must not stop the Trigger Bot.
        s.test("1018-bloodcamp-map-type", HxBloodCampCases::mapType);
        // blood-giant-esp-1022: the F7 Blood Room's reanimated giant, and mob-type icons in a blood mob's tag.
        s.test("1022-bloodcamp-giant-esp", HxBloodCampCases::giantEsp);
        // doc-blood-1101 (to-do Doc, 2026-11-01): BLOOD CAMP STUFF and STARRED MOB HIGHLIGHT.
        s.test("1101-bloodcamp-exclusions", HxBloodCampCases::exclusions);
        s.test("1101-bloodcamp-primal-fear", HxBloodCampCases::primalFearTrip);
        s.test("1101-bloodcamp-aura-late-pick", HxBloodCampCases::auraLatePick);
        s.test("1101-bloodcamp-mage-only", HxBloodCampCases::mageOnly);
        s.test("1119-bloodcamp-mage-only-swap", HxBloodCampCases::mageOnlySwap);
        s.test("1101-bloodcamp-teleport-step", HxBloodCampCases::teleportStep);
        s.test("1231-bloodcamp-resent", HxBloodCampCases::resentStand);
        s.test("1101-bloodcamp-stats", HxBloodCampCases::stats);
        s.test("1123-bloodcamp-nonmage-stats", HxBloodCampCases::nonMageStats);
        s.test("1102-bloodcamp-watcher-bar", HxBloodCampCases::watcherBar);
        s.test("1125-bloodcamp-watcher-bar-rounded", HxBloodCampCases::watcherBarRounded);
        s.test("1125-bloodcamp-nevermiss-ping", HxBloodCampCases::neverMissPing);
        s.test("1102-bloodcamp-npc-deaths", HxBloodCampCases::npcDeaths);
        s.test("1102-bloodcamp-hud-boss", HxBloodCampCases::hudBoss);
        s.test("1209-bloodcamp-predict-end-hud", HxBloodCampCases::predictEndHud);
        // bloodcamp2-1102 (owner's F7 camp 2026-11-02): a missed wall spawn, slow Trigger Bot clicks, a Watchful Eye drawn.
        s.test("1102-bloodcamp-wall-spawn", HxBloodCampCases::wallSpawn);
        s.test("1102-bloodcamp-tag-latency", HxBloodCampCases::tagLatency);
        s.test("1102-bloodcamp-watchful-eye", HxBloodCampCases::watchfulEye);
        // bloodcamp2-1102, owner's camp run 3: a box missed (Watcher out of the world, unknown skins), a trip taking an
        // older blood mob, and a hit mob left alive.
        s.test("1102-bloodcamp-missed-box", HxBloodCampCases::missedBox);
        s.test("1102-bloodcamp-trip-steal", HxBloodCampCases::tripSteal);
        s.test("1102-bloodcamp-hit-alive", HxBloodCampCases::hitAlive);

        // nevermiss-1102 (owner 2026-11-03): Never Miss ON = no Trigger Offset, no kill timer, attack the tick after spawn.
        s.test("1102-bloodcamp-nevermiss-offset", HxBloodCampCases::neverMissOffset);
        // bctrig-1104 (killer560, 2026-11-04: "blood camp triggerbot still kills before the kill alert goes off"): Never
        // Miss waits for KILL now; the 1102 case asserted the opposite.
        s.test("1104-bloodcamp-nevermiss-waits-kill", HxBloodCampCases::neverMissKillTimer);
        s.test("1102-bloodcamp-nevermiss-offspot", HxBloodCampCases::neverMissOffSpot);
        s.test("1102-bloodcamp-nevermiss-rehit", HxBloodCampCases::neverMissRehit);
        s.test("1102-bloodcamp-nevermiss-tab", HxBloodCampCases::neverMissTab);
        // atkspeed-1103 (owner 2026-11-03: "Have it read attack speed ... fire it as soon as possible for blood camp").
        s.test("1103-bloodcamp-atkspeed-parse", HxBloodCampCases::atkSpeedParse);
        s.test("1103-bloodcamp-atkspeed-next", HxBloodCampCases::atkSpeedNext);
        s.test("1103-bloodcamp-overlap-trips", HxBloodCampCases::overlapTrips);
        s.test("1103-bloodcamp-watcher-line", HxBloodCampCases::watcherLine);
        // bctrig-1104: Mob Ticks start at the first spawn after the kill timer; KILL on game time, never the ping clock.
        s.test("1104-bloodcamp-stats-spawn", HxBloodCampCases::statsSpawn);
        s.test("1109-bloodcamp-lost-far", c -> statsFar(c, false));
        s.test("1109-bloodcamp-lost-far-partial", c -> statsFar(c, true));
        s.test("1108-bloodcamp-party-wire", HxBloodCampCases::partyWire);
        s.test("1104-bloodcamp-gametime", HxBloodCampCases::gameTimeKill);
        s.test("1101-esp-fels", HxBloodCampCases::fels);
        s.test("1101-esp-starred-memory", HxBloodCampCases::starredMemory);
        s.test("1101-esp-mimic", HxBloodCampCases::mimic);
        // mobespscan-1105: Mob ESP reads a stand's name only when it changes, not every tick.
        s.test("1105-esp-scan", HxBloodCampCases::espScan);
        // untestbugs-1109 (16b): Work Just Outside Blood Room, and his own use / attack / swap / container click in the same tick.
        s.test("1109-bloodcamp-outside", HxBloodCampCases::outsideRoom);
        s.test("1204-bloodtrigger-holditems", HxBloodCampCases::holdItems);
        s.test("1206-bloodtrigger-bestweapon", HxBloodCampCases::bestWeaponKeeps);
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK}) {
            s.test("1109-same-bloodcamp-" + a.name().toLowerCase(Locale.ROOT), c -> sameTickOutside(c, a, 0));
        }
        // bloodcamp-count-2tick-1125: the Trigger Bot on Never Miss (his setting, whose miss retry now goes at the weapon's pace).
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK}) {
            s.test("1125-same-bloodcamp-nevermiss-" + a.name().toLowerCase(Locale.ROOT), c -> {
                sameNeverMiss = true;
                try {
                    sameTickOutside(c, a, 0);
                } finally {
                    sameNeverMiss = false;
                }
            });
        }
        // bloodaura-rotate-1118: the Aura's two modes at their fastest, with his own action (or a teleport accept) in the tick of its hit.
        for (int who = 1; who <= 2; who++) {
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK,
                    dev.testkit.gametest.SameTick.Act.TP}) { // USE_KEY is his same right-click packet as USE; its feature/his split cannot tell a bow shot from his click
                final int w = who;
                s.test("1118-same-bloodaura-" + (who == 1 ? "rotate-" : "norotate-") + a.name().toLowerCase(Locale.ROOT),
                        c -> sameTickOutside(c, a, w));
            }
        }
        // aimbank-player-1127: Human Turn Paths. A/B against the formula turn, and the same-tick cases with a bank turn running.
        s.test("1127-hx-bloodcamp-aimbank-ab", HxBloodCampCases::aimBankAb);
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK,
                dev.testkit.gametest.SameTick.Act.TP}) {
            s.test("1127-same-bloodaura-aimbank-" + a.name().toLowerCase(Locale.ROOT), c -> {
                sameBank = true;
                try {
                    sameTickOutside(c, a, 1);
                } finally {
                    sameBank = false;
                }
            });
        }
        s.test("1118-bloodaura-exclusive", HxBloodCampCases::auraExclusive);
        s.test("1118-bloodaura-norotate", HxBloodCampCases::auraNoRotate);
        s.test("1118-bloodaura-preaim", HxBloodCampCases::auraPreAim);
        // Move Around (cheat, Aura): it walks him, yields to his keys, flees TNT, and off it never touches a key.
        s.test("1118-bloodaura-walk", c -> auraWalk(c, 0));
        s.test("1118-bloodaura-walk-off", c -> auraWalk(c, 1));
        s.test("1118-bloodaura-walk-hiskeys", c -> auraWalk(c, 2));
        s.test("1118-bloodaura-walk-outside", c -> auraWalk(c, 3));
        s.test("1118-bloodaura-walk-leave", c -> auraWalk(c, 4));
        s.test("1118-bloodaura-walk-tnt", HxBloodCampCases::auraWalkTnt);
        for (int who = 1; who <= 2; who++) {
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK,
                    dev.testkit.gametest.SameTick.Act.TP}) { // USE_KEY is his same right-click packet as USE; its feature/his split cannot tell a bow shot from his click
                final int w = who;
                s.test("1118-same-bloodwalk-" + (who == 1 ? "rotate-" : "norotate-") + a.name().toLowerCase(Locale.ROOT),
                        c -> sameTickOutside(c, a, w, 1));
            }
            final int w2 = who;
            s.test("1118-same-bloodwalk-" + (who == 1 ? "rotate" : "norotate") + "-hiskeys",
                    c -> sameTickOutside(c, dev.testkit.gametest.SameTick.Act.USE, w2, 2));
        }
        // bloodcamp-move-1129 (killer560's walking camp of 11-29): a looser look before the kill timer, the giant's aim height,
        // human error while walking, shaped 180 turns, the look back to the middle and idle looks, Miss Percent.
        s.test("1129-bloodmove-loose", HxBloodCampCases::moveLoose);
        s.test("1129-bloodmove-giant", HxBloodCampCases::moveGiant);
        s.test("1129-bloodmove-walk-aim", HxBloodCampCases::moveWalkAim);
        s.test("1129-bloodmove-flick", HxBloodCampCases::moveFlick);
        s.test("1129-bloodmove-idle", HxBloodCampCases::moveIdle);
        s.test("1129-bloodmove-miss", HxBloodCampCases::moveMiss);
        // Miss Percent 100: the early click with his own action in its tick; who 0 = Trigger Bot, 1 = Aura / Rotate. No TP rows:
        // the gate's quiet tick after a server position holds every Blood Camp click, and the 1118 TP rows prove that hold.
        for (int who = 0; who <= 1; who++) {
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK}) {
                final int w = who;
                s.test("1129-same-bloodmiss-" + (who == 1 ? "rotate-" : "trigger-") + a.name().toLowerCase(Locale.ROOT), c -> {
                    sameMiss = true;
                    try {
                        sameTickOutside(c, a, w);
                    } finally {
                        sameMiss = false;
                    }
                });
            }
        }
        // bloodcamp-move-1129-b: Move Around's Wall Corner (wait in a wall corner, out for the kill, back) and Go To Portal When
        // Done (2-3 blocks from the portal under 300 score, inside it at 300), and both with his own action in the walk's tick.
        s.test("1129-bloodcorner-rotations", HxBloodCampCases::cornerRotations);
        s.test("1129-bloodcorner-killtimer", HxBloodCampCases::cornerKillTimer);
        s.test("1129-bloodportal-wait", c -> portalWalk(c, false));
        s.test("1129-bloodportal-300", c -> portalWalk(c, true));
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK}) {
            // No TP rows: the 1118 ones prove the gate's hold of a click in an accept's tick, for every Blood Camp click.
            s.test("1129-same-bloodcorner-" + a.name().toLowerCase(Locale.ROOT), c -> sameTickOutside(c, a, 1, 3));
            s.test("1129-same-bloodportal-" + a.name().toLowerCase(Locale.ROOT), c -> samePortal(c, a));
        }
        // Row names, spelled out for the train preflight (it greps each listed name): 1129-same-bloodbest-use,
        // 1129-same-bloodbest-attack, 1129-same-bloodbest-swap, 1129-same-bloodbest-click, 1129-same-bloodcorner-use,
        // 1129-same-bloodcorner-attack, 1129-same-bloodcorner-swap, 1129-same-bloodcorner-click.
        // bloodcamp-boomer-1129: Best Weapon (the hardest-hitting hotbar weapon, swapped to before the kill) and Kill
        // Silverfish (the Aura kills silverfish only with no blood mob to aim at), and Best Weapon's swap with his own
        // action in its tick.
        s.test("1129-bloodbest-pick", HxBloodCampCases::bestPick);
        s.test("1129-bloodaura-silverfish", HxBloodCampCases::auraSilverfish);
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK}) {
            s.test("1129-same-bloodbest-" + a.name().toLowerCase(Locale.ROOT), c -> {
                sameBest = true;
                try {
                    sameTickOutside(c, a, 1);
                } finally {
                    sameBest = false;
                }
            });
        }
    }

    // ---- 1022 -------------------------------------------------------------------------------------------------------

    /**
     * killer560, 2026-10-22 (F7 Blood Room screenshot): a giant tagged "MINIBOSS" over "<icon><icon> Boomer Giant 25.3M❤"
     * was not highlighted by Blood Mobs ESP. Until mod blood-giant-esp-1022 the name-tag pattern knew no plain "Giant"
     * and no mob-type icons, and a giant is never thrown as a skull, so nothing tagged it; and with ESP off the line of
     * sight went to the giant's eye, 10.4 blocks up, which is in the room's ceiling. Here a giant stands with its eye above
     * a stone ceiling and its body in plain view, ESP (through walls) OFF, with the screenshot's two tags; beside it a husk
     * tagged "[Lv79] <icon> Parasite 33,333/33,333❤" (the same screenshot's Parasite). Both must be drawn blood red. The
     * icon characters Hypixel really sends are not known (only how its pack draws them); any symbol stands in for them.
     */
    private static void giantEsp(Session c) {
        String ceiling = "-417 159 -428 -410 159 -421";
        try (HxKit.Settings s = base(c)) {
            boolean[] was = c.onClient(mc -> new boolean[]{(Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"),
                    (Boolean) Mod.call(Mod.cfg(ESP_CFG), "isMobEspRaw")});
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was[0]))
                    .custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setMobEsp", false),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setMobEsp", was[1]));
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            c.server().command("fill " + ceiling + " minecraft:smooth_stone replace minecraft:air");
            c.server().command("summon giant -413.5 151 -424.5 {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"bloodgiant\"}");
            c.server().command("summon armor_stand -413.5 163.9 -424.5 {Tags:[\"bcdecoy\"],Invisible:1b,NoGravity:1b,"
                    + "Marker:1b,CustomNameVisible:1b,CustomName:\"MINIBOSS\"}");
            c.server().command("summon armor_stand -413.5 163.3 -424.5 {Tags:[\"bcdecoy\"],Invisible:1b,NoGravity:1b,"
                    + "Marker:1b,CustomNameVisible:1b,CustomName:\"☣♜ Boomer Giant 25.3M❤\"}");
            taggedHusk(c, "iconparasite", "[Lv79] ☠ Parasite 33,333/33,333❤", -421.0, -417.5);
            c.ctx().waitTicks(3);
            // The case is only about the ceiling if his eye cannot see the giant's eye, and can see its body.
            boolean[] rays = c.onClient(mc -> {
                net.minecraft.world.entity.Entity g = mc.level.getEntity(clientId(mc, "bloodgiant"));
                if (g == null) {
                    return null;
                }
                Vec3 eye = mc.player.getEyePosition();
                java.util.function.Function<Vec3, Boolean> clear = p -> mc.level.clip(new net.minecraft.world.level.ClipContext(
                        eye, p, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, g)).getType()
                        == net.minecraft.world.phys.HitResult.Type.MISS;
                return new boolean[]{clear.apply(g.getEyePosition()), clear.apply(g.getBoundingBox().getCenter())};
            });
            c.check(rays != null, "the giant never reached the client - nothing was tested");
            if (rays == null) {
                return;
            }
            c.note("giant eye visible " + rays[0] + ", giant body visible " + rays[1]);
            c.check(!rays[0] && rays[1], "the ceiling does not hide the giant's eye while showing its body - nothing was tested");
            Object[] seen = new Object[2];
            for (int i = 0; i < 60; i++) {
                c.ctx().waitTicks(1);
                if (i >= 20) {
                    Object[] r = c.onClient(mc -> {
                        @SuppressWarnings("unchecked")
                        Map<Integer, Integer> drawn = (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
                        return new Object[]{drawn.get(clientId(mc, "bloodgiant")), drawn.get(clientId(mc, "iconparasite"))};
                    });
                    seen = r;
                    if (Integer.valueOf(red).equals(r[0]) && Integer.valueOf(red).equals(r[1])) {
                        break;
                    }
                }
            }
            c.note("Boomer Giant: ESP color " + seen[0] + "; [Lv79] <icon> Parasite: ESP color " + seen[1] + "; red "
                    + Integer.toHexString(red));
            c.check(Integer.valueOf(red).equals(seen[0]), "the Blood Room giant was not highlighted red");
            c.check(Integer.valueOf(red).equals(seen[1]), "the blood mob with a mob-type icon in its tag was not highlighted red");
        } finally {
            clearDecoys(c);
            c.server().command("fill " + ceiling + " minecraft:air replace minecraft:smooth_stone");
            c.hx().removeStands();
        }
    }

    // ---- 1018 -------------------------------------------------------------------------------------------------------

    /**
     * killer560, 2026-10-18: "I just tired blood camp triggerbot and it wasnt working in f1." Until mod blood-ap3-1018 the
     * map's room type, whenever it had one, decided "in the Blood Room" alone - and the same F1 run showed his Blood Room
     * "as a random room on the map". Here the map is made to call the room he stands in NORMAL while he stands in the
     * Watcher's tile: the Trigger Bot must still click. Then, with the Watcher one tile over and the map saying NORMAL,
     * it must not (the room gate still works). The map type goes through the mod's test hook; a jar without the hook
     * cannot be told what the map says, so it fails here.
     */
    private static void mapType(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            s.custom(() -> Mod.staticCall(BC, "setTestMapRoomType", "NORMAL"),
                    () -> Mod.staticCall(BC, "setTestMapRoomType", (Object) null));
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            Trip in = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("map says NORMAL, he is in the Watcher's tile: " + fmt(in));
            c.check(in.tracked, "the trip was never tracked - nothing was tested");
            c.check(in.inRoom, "with the map calling it NORMAL, Blood Camp did not see the Blood Room he and the Watcher are in");
            if (cheat) {
                c.check(in.clicks >= 1 && !in.serverAttacks.isEmpty(), "the Trigger Bot did not click in the Blood Room"
                        + " because the map called it NORMAL");
            }
            watcher(c, WATCHER_OUT);
            stand(c, 0f, 0f);
            Trip out = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("map says NORMAL, Watcher one tile over: " + fmt(out));
            c.check(!out.inRoom && out.clicks == 0 && out.serverAttacks.isEmpty(),
                    "outside the Watcher's tile with the map saying NORMAL it still acted");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- shared -----------------------------------------------------------------------------------------------------

    /** HURTABLE 20 health, FRAGILE 1 (one hit kills it), INVULNERABLE takes no damage. */
    private enum Mob { NONE, HURTABLE, INVULNERABLE, FRAGILE, WEAK }

    /** Run on the test thread at each tick of the next trip (server commands mid-trip), then cleared. */
    private static java.util.function.IntConsumer nextServerStep;

    /** Set before a trip: summon its husk this many ticks after the mob is due instead of as soon as it is tracked
     *  (null = at once). The trip records the server tick it was summoned on and the clicks sent before it. */
    private static Integer nextSummonDelay;
    /** Set before a trip: the custom name its husk gets instead of "blood" (doc-blood-1101: a Primal Fear on the spot). */
    private static String nextHuskName;
    /** Set before a trip: its first step is an absolute teleport packet of this many blocks, then two nudges. */
    private static Double nextTeleportStep;
    /** Set before a trip: the server removes its skull stand at this tick of the trip (bloodcamp2-1102: Hypixel removes the
     *  skull around when the mob appears), null = at the end. */
    private static Integer nextRemoveStandAt;
    /** Set before a trip: its husk is summoned (and aimed at) this many blocks along +x from the predicted landing spot. */
    private static Double nextSummonDx;
    private static long lastSummonTick = -1;
    private static int lastClicksBeforeSummon = -1;

    /** What one trip measured. */
    private record Trip(boolean tracked, Vec3 end, double killAt, double triggerAt, int clicks, int attacks,
                        int retries, List<Long> serverAttacks, long firstTick, double due, List<float[]> looks,
                        Vec3 auraPoint, boolean everTurning, boolean inRoom) {
        Double serverLead() {
            return serverAttacks.isEmpty() ? null : firstTick + due - serverAttacks.get(0);
        }
    }

    private static String head(String texture) {
        return "player_head[profile={properties:[{name:\"textures\",value:\"" + texture + "\"}]}]";
    }

    private static String anyOf(Object set) {
        return (String) ((Collection<?>) set).iterator().next();
    }

    private static Vec3 endVector() {
        Map<?, ?> mobs = (Map<?, ?>) Mod.field(Mod.ROOT + BC, "bloodMobs");
        for (Object data : mobs.values()) {
            Object end = Mod.field(data, "endVector");
            if (end != null) {
                return (Vec3) end;
            }
        }
        return null;
    }

    private static int intStat(Session c, String method) {
        return c.onClient(mc -> (Integer) Mod.staticCall(BC, method));
    }

    /** Blood Camp on, in a "dungeon", sounds off, everything automated off; the case turns on what it tests. */
    private static HxKit.Settings base(Session c) {
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        HxKit.Settings s = new HxKit.Settings(c)
                .custom(() -> Mod.staticCall("util.SkyblockGate", "setEnabled", false),
                        () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas))
                .custom(() -> Mod.staticCall("secrets.DungeonState", "setRoomSim", true),
                        () -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false))
                // 0 Attack Speed, as these cases were written for (atkspeed-1103: a stat never shown is taken as the cap now;
                // the 1103-bloodcamp-atkspeed cases test that path and the tab line itself).
                .custom(() -> rememberAs(0), () -> rememberAs(-1))
                .with(BC_CFG, "Enabled", true)
                .with(BC_CFG, "ShowOverlay", true)
                .with(BC_CFG, "CountdownStartSound", false)
                .with(BC_CFG, "KillSound", false);
        if (Mod.isCheat()) {
            // Clicks between the registering hits (bloodcamp-3-1015) would add attacks every case here counts; 189
            // switches them back on to test them.
            s.custom(() -> Mod.staticCall(BC, "setHumanClicks", false), () -> Mod.staticCall(BC, "setHumanClicks", true));
        }
        if (Mod.isCheat()) {
            s.with(BC_CFG, "TriggerBotEnabled", false).with(BC_CFG, "AuraEnabled", false)
                    .with(BC_CFG, "AuraFreecam", false).with(BC_CFG, "AutoDetectLag", true)
                    .with(BC_CFG, "TriggerOffsetTicks", 1); // +1 = one tick late (positive late since mod doc-blood-1101)
        }
        return s;
    }

    /** He stands on the platform looking at {@code yaw}/{@code pitch}; no container open. */
    private static void stand(Session c, float yaw, float pitch) {
        standAt(c, PX, PZ, yaw, pitch);
    }

    /** {@link #stand} at (x, 151, z). */
    private static void standAt(Session c, double x, double z, float yaw, float pitch) {
        c.server().command(String.format(Locale.ROOT, "execute in minecraft:overworld run tp @a %.2f 151 %.2f %.1f %.1f", x, z, yaw, pitch));
        c.ctx().waitTicks(5);
        c.onClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            return null;
        });
        c.ctx().waitTicks(2);
    }

    /** The Watcher's skull stand at {@code at}; waits until Blood Camp has him. */
    private static void watcher(Session c, double[] at) {
        // Every case stands him after this, so the first case of a filtered run has him wherever the case before left him,
        // too far for the stand to reach his client.
        if (c.onClient(mc -> mc.player.position().distanceTo(new Vec3(at[0], at[1], at[2])) > 32)) {
            stand(c, 0f, 0f);
        }
        c.hx().removeStands();
        c.ctx().waitTicks(3);
        String tex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "WATCHER_SKULL_TEXTURES")));
        java.util.function.Predicate<Minecraft> seen = mc -> {
            Object id = Mod.field(Mod.ROOT + BC, "watcherEntityId");
            return id != null && mc.level.getEntity((Integer) id) != null
                    && mc.level.getEntity((Integer) id).position().distanceTo(new Vec3(at[0], at[1], at[2])) < 1.0;
        };
        // Placed once more when Blood Camp has not picked him up in 200 ticks (bloodcamp-boomer-1129: the 1129-same-bloodcorner
        // rows timed out here now and then on the second PC, n1/n2, while the same rows passed in n3).
        for (int attempt = 0; ; attempt++) {
            c.hx().stand(at[0], at[1], at[2], null, "marker", false, "invisible", false, "helmet", head(tex));
            try {
                c.waitUntil("Blood Camp sees the Watcher", seen, 200);
                return;
            } catch (AssertionError e) {
                if (attempt == 1) {
                    throw e;
                }
                c.note("the Watcher was not seen in 200 ticks: placed again");
                c.hx().removeStands();
                c.ctx().waitTicks(5);
            }
        }
    }

    /** The yaw/pitch from his eye to {@code p}. */
    private static float[] look(Minecraft mc, Vec3 p) {
        Vec3 d = p.subtract(mc.player.getEyePosition());
        return new float[]{(float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)))};
    }

    /**
     * One blood mob trip (792's): three move packets a tick apart from the server, a husk on the predicted spot as
     * soon as the trip is tracked. {@code aimManually}: the case points him at the husk's chest every tick (no Aura).
     * {@code each(tick, mc)} runs on the client every tick after that. Runs until {@code extra} ticks past the mob's due
     * moment (the first wave is due 78.8 ticks after its first packet, later ones 38.8).
     */
    private static Trip trip(Session c, Mob mob, boolean aimManually, int extra, BiConsumer<Integer, Minecraft> each) {
        boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
        double scale = firstWave ? 16.1 : 11.9;
        double due = (firstWave ? 40 : 0) + 38 + 0.8;
        double x0 = -420.5 - scale - 1.0;
        String mobTex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "MOB_SKULL_TEXTURES")));
        c.onClient(mc -> {
            Mod.setField(BC, "lastKillableAt", Double.NaN);
            Mod.setField(BC, "lastTriggerAt", Double.NaN);
            Mod.setField(BC, "lastAuraPoint", null);
            if (Mod.isCheat()) {
                Mod.staticCall(BC, "resetAuraStats");
            }
            return null;
        });
        boolean cheat = Mod.isCheat();
        int clicks0 = intStat(c, "triggerClicks");
        int attacks0 = intStat(c, "triggerAttacks");
        int retries0 = cheat ? intStat(c, "triggerRetries") : 0;
        Double tpStep = nextTeleportStep;
        nextTeleportStep = null;
        Integer removeStandAt = nextRemoveStandAt;
        nextRemoveStandAt = null;
        String huskName = nextHuskName == null ? "blood" : nextHuskName;
        nextHuskName = null;
        double summonDx = nextSummonDx == null ? 0.0 : nextSummonDx;
        nextSummonDx = null;
        String uuid = c.hx().stand(x0 - (tpStep == null ? 0.0 : tpStep), 151.0, -417.5, null, "marker", false, "invisible",
                false, "helmet", head(mobTex));
        long firstTick = -1;
        boolean tracked = false;
        Vec3 end = null;
        List<float[]> looks = new ArrayList<>();
        Vec3 auraPoint = null;
        boolean everTurning = false;
        boolean inRoom = false;
        long since = c.hx().head();
        try {
            c.ctx().waitTicks(10);
            for (int i = 0; i < 3; i++) {
                long t = tpStep != null && i == 0
                        ? c.hx().call("entity.teleport", "uuid", uuid, "x", x0, "y", 151.0, "z", -417.5).getAsLong()
                        : c.hx().call("entity.nudge", "uuid", uuid, "dx", 1.2).getAsLong();
                if (firstTick < 0) {
                    firstTick = t;
                }
                c.ctx().waitTicks(1);
            }
            c.waitUntil("the trip is tracked", mc -> endVector() != null, 100);
            tracked = true;
            end = c.onClient(mc -> endVector());
            Integer delay = nextSummonDelay;
            nextSummonDelay = null;
            lastSummonTick = -1;
            lastClicksBeforeSummon = -1;
            int summonAt = delay == null ? 0 : Math.max(0, (int) Math.ceil(due) - 3 + delay);
            Vec3 chest = end.add(summonDx, 1.4, 0);
            int ticks = (int) Math.ceil(due) + extra;
            for (int i = 0; i < ticks; i++) {
                final int tick = i;
                if (nextServerStep != null) {
                    nextServerStep.accept(i);
                }
                if (removeStandAt != null && i == removeStandAt) {
                    c.hx().call("entity.remove", "uuid", uuid);
                }
                if (i == summonAt && mob != Mob.NONE) {
                    lastClicksBeforeSummon = intStat(c, "triggerClicks") - clicks0;
                    c.server().command(String.format(Locale.ROOT, "summon husk %.3f %.3f %.3f {Tags:[\"bc1015\"],NoAI:1b,"
                                    + "NoGravity:1b,CustomName:\"%s\",Silent:1b,PersistenceRequired:1b,Health:%s%s}",
                            end.x + summonDx, end.y, end.z, huskName, mob == Mob.FRAGILE ? "1f" : mob == Mob.WEAK ? "3f" : "20f", mob == Mob.INVULNERABLE ? ",Invulnerable:1b" : ""));
                    lastSummonTick = c.hx().call("server.tick").getAsLong();
                }
                Object[] r = c.onClient(mc -> {
                    if (aimManually) {
                        float[] l = look(mc, chest);
                        mc.player.setYRot(l[0]);
                        mc.player.setXRot(l[1]);
                    }
                    if (each != null) {
                        each.accept(tick, mc);
                    }
                    boolean turning = Mod.isCheat() && (Boolean) Mod.staticCall(BC, "auraTurning");
                    return new Object[]{new float[]{mc.player.getYRot(), mc.player.getXRot()},
                            Mod.staticCall(BC, "lastAuraPoint"), turning, Mod.staticCall(BC, "lastInBloodRoom")};
                });
                looks.add((float[]) r[0]);
                if (r[1] != null) {
                    auraPoint = (Vec3) r[1];
                }
                everTurning |= (Boolean) r[2];
                inRoom |= (Boolean) r[3];
                c.ctx().waitTicks(1);
            }
        } finally {
            nextServerStep = null;
            c.hx().call("entity.remove", "uuid", uuid);
            c.server().command("kill @e[tag=bc1015]");
            c.ctx().waitTicks(5);
        }
        List<Long> serverAttacks = new ArrayList<>();
        for (JsonObject e : c.hx().events(since, "attack_entity")) {
            serverAttacks.add(e.get("tick").getAsLong());
        }
        double killAt = c.onClient(mc -> (Double) Mod.staticCall(BC, "lastKillableAt"));
        double trig = c.onClient(mc -> (Double) Mod.staticCall(BC, "lastTriggerAt"));
        int clicks = intStat(c, "triggerClicks") - clicks0;
        int attacks = intStat(c, "triggerAttacks") - attacks0;
        int retries = (cheat ? intStat(c, "triggerRetries") : 0) - retries0;
        return new Trip(tracked, end, killAt, trig, clicks, attacks, retries, serverAttacks, firstTick, due, looks,
                auraPoint, everTurning, inRoom);
    }

    private static String fmt(Trip t) {
        return String.format(Locale.ROOT, "kill timer at %.1f ticks left, first click %s, %d click(s) (%d retries), %d"
                        + " attack(s), server attack ticks %s (first %s), in room %s",
                t.killAt, Double.isNaN(t.triggerAt) ? "none" : String.format(Locale.ROOT, "at %.1f", t.triggerAt),
                t.clicks, t.retries, t.attacks, t.serverAttacks, t.serverLead() == null ? "never"
                        : String.format(Locale.ROOT, "%.1f ticks before due", t.serverLead()), t.inRoom);
    }

    /** Per-tick changes of a look sequence, {yaw, pitch}. */
    private static List<float[]> steps(List<float[]> looks) {
        List<float[]> out = new ArrayList<>();
        for (int i = 1; i < looks.size(); i++) {
            float dy = net.minecraft.util.Mth.wrapDegrees(looks.get(i)[0] - looks.get(i - 1)[0]);
            float dp = looks.get(i)[1] - looks.get(i - 1)[1];
            out.add(new float[]{dy, dp});
        }
        return out;
    }

    private static double gcd(Minecraft mc) {
        double f = mc.options.sensitivity().get() * 0.6 + 0.2;
        return f * f * f * 8.0 * 0.15;
    }

    /** Whether his body look from the eye meets {@code box}. */
    private static boolean bodyHits(Minecraft mc, AABB box) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 dir = Vec3.directionFromRotation(mc.player.getXRot(), mc.player.getYRot());
        return box.clip(eye, eye.add(dir.scale(10))).isPresent() || box.contains(eye);
    }

    /** Yaw that puts the landing spot ~70 degrees to his right. */
    private static final float AWAY_YAW = 26.6f + 70f;

    // ---- 177 --------------------------------------------------------------------------------------------------------

    private static void offset(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
                int def = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(BC_CFG), "getTriggerOffsetTicks"));
                c.note("Trigger Offset as he finds it: " + def);
            }
            // Positive Trigger Offset is LATE since mod doc-blood-1101 (killer560, 2026-11-01: slider left early, right late).
            int[] offsets = cheat ? new int[]{1, 0, -2, 5} : new int[]{0};
            for (int off : offsets) {
                if (cheat) {
                    c.onClient(mc -> {
                        Mod.call(Mod.cfg(BC_CFG), "setTriggerOffsetTicks", off);
                        return null;
                    });
                }
                stand(c, 0f, 0f);
                Trip t = trip(c, Mob.HURTABLE, true, 20, null);
                c.note("offset " + off + ": " + fmt(t));
                c.check(t.tracked, "offset " + off + ": the trip was never tracked");
                c.check(!Double.isNaN(t.killAt), "offset " + off + ": the kill timer never went off");
                if (!cheat) {
                    c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                    continue;
                }
                // One click on time, never retried as a miss. Since bloodcamp2-1102 run 3 a mob that survives the hit (this
                // husk does: a fist does 1 of its 20) is clicked again after its hurt flash, at the weapon's 10 ticks.
                c.check(t.attacks >= 1 && t.retries == 0 && gaps(t.serverAttacks).stream().allMatch(g -> g >= 10),
                        "offset " + off + ": want one attack on time and no miss retry, got " + t.clicks + " click(s), "
                                + t.retries + " retries, attack gaps " + gaps(t.serverAttacks));
                double late = t.killAt - t.triggerAt;
                c.check(Math.abs(late - off) < 0.01, String.format(Locale.ROOT,
                        "offset %d: the click went %.1f ticks after the kill timer, want %d", off, late, off));
                if (off == 1) {
                    Double lead = t.serverLead();
                    c.check(lead != null && lead < 0, "offset +1: the attack reached the server " + lead
                            + " ticks BEFORE the countdown's end, want after it");
                }
            }
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 178 --------------------------------------------------------------------------------------------------------

    private static void room(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true); // Trigger Bot and Aura are exclusive: the Aura outside first, the Trigger Bot below
            }
            // Outside: the Watcher one room tile over. He aims at the mob himself (so only the room gate can stop the
            // Trigger Bot), and the Aura must not even pick a target.
            watcher(c, WATCHER_OUT);
            stand(c, 0f, 0f);
            Trip out = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("Watcher one tile over: " + fmt(out) + ", aura turning " + out.everTurning + ", aura point "
                    + out.auraPoint);
            c.check(out.tracked, "outside: the trip was never tracked (the overlay still has to work outside)");
            c.check(!out.inRoom, "outside: Blood Camp thought he was in the Blood Room");
            c.check(out.clicks == 0 && out.serverAttacks.isEmpty(), "outside the Blood Room the Trigger Bot clicked "
                    + out.clicks + " time(s)");
            c.check(!out.everTurning && out.auraPoint == null, "outside the Blood Room the Aura aimed at " + out.auraPoint);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true); // turns the Aura off
                stand(c, 0f, 0f);
                Trip out2 = trip(c, Mob.HURTABLE, true, 20, null);
                c.check(out2.clicks == 0 && out2.serverAttacks.isEmpty(), "outside the Blood Room the Trigger Bot clicked "
                        + out2.clicks + " time(s)");
            }
            // Back in his tile: the same trip is clicked (control - the case CAN see a click).
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            Trip in = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("Watcher in his tile: " + fmt(in));
            c.check(in.inRoom, "in his tile Blood Camp did not see the Blood Room");
            if (cheat) {
                c.check(in.clicks >= 1 && !in.serverAttacks.isEmpty(), "control: in the Blood Room nothing was clicked");
            }
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 179 --------------------------------------------------------------------------------------------------------

    private static void aimHeight(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            // Empty landing spot: 1.5 above it.
            stand(c, AWAY_YAW, 10f);
            Trip empty = trip(c, Mob.NONE, false, 10, null);
            // A husk on it: its upper chest; and his body look ends on the husk.
            stand(c, AWAY_YAW, 10f);
            boolean[] onHusk = {false};
            int[] lastTick = {-1};
            Trip husk = trip(c, Mob.HURTABLE, false, 10, (i, mc) -> {
                if (i > lastTick[0]) {
                    lastTick[0] = i;
                    Vec3 e = endVector();
                    if (e != null) {
                        onHusk[0] = bodyHits(mc, new AABB(e.x - 0.3, e.y + 1.0, e.z - 0.3, e.x + 0.3, e.y + 1.95, e.z + 0.3));
                    }
                }
            });
            c.note("empty spot: aura point " + empty.auraPoint + " for landing " + empty.end);
            c.note("husk: aura point " + husk.auraPoint + " for landing " + husk.end + "; body ends on its upper half "
                    + onHusk[0]);
            if (!cheat) {
                c.check(empty.auraPoint == null && husk.auraPoint == null, "legit jar: an Aura aimed");
                return;
            }
            c.check(empty.auraPoint != null && husk.auraPoint != null, "the Aura never aimed");
            double hEmpty = empty.auraPoint.y - empty.end.y;
            double hHusk = husk.auraPoint.y - husk.end.y;
            c.check(hEmpty >= 1.3 && hEmpty <= 1.7, String.format(Locale.ROOT,
                    "empty landing spot: aimed %.2f above it, want about 1.5 (it used to be 0, the feet)", hEmpty));
            c.check(hHusk >= 1.2 && hHusk <= 1.6, String.format(Locale.ROOT,
                    "husk (1.95 tall): aimed %.2f above its feet, want its upper chest (~1.4)", hHusk));
            c.check(onHusk[0], "the Aura's turn did not end with his body on the husk's upper half");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 180 --------------------------------------------------------------------------------------------------------

    private static void humanTurn(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            // One hit kills it, so the Aura (which now attacks) has no second approach to overwrite the reaction time.
            Trip t = trip(c, Mob.FRAGILE, false, 10, null);
            List<float[]> st = steps(t.looks);
            double total = 0;
            int moving = 0;
            float maxY = 0;
            float maxP = 0;
            int offGrid = 0;
            double g = c.onClient(HxBloodCampCases::gcd);
            int firstMove = -1;
            for (int i = 0; i < st.size(); i++) {
                float[] d = st.get(i);
                double m = Math.hypot(d[0], d[1]);
                total += m;
                if (m > 1e-4) {
                    moving++;
                    if (firstMove < 0) {
                        firstMove = i;
                    }
                    for (float v : d) {
                        double counts = v / g;
                        if (Math.abs(counts - Math.round(counts)) > 0.02) {
                            offGrid++;
                        }
                    }
                }
                maxY = Math.max(maxY, Math.abs(d[0]));
                maxP = Math.max(maxP, Math.abs(d[1]));
            }
            if (!cheat) {
                c.check(total < 0.01, "legit jar: he was turned " + total + " degrees");
                return;
            }
            float modMaxY = c.onClient(mc -> (Float) Mod.staticCall(BC, "auraMaxTickYaw"));
            float modMaxP = c.onClient(mc -> (Float) Mod.staticCall(BC, "auraMaxTickPitch"));
            int reaction = intStat(c, "auraLastReactionTicks");
            StringBuilder trace = new StringBuilder();
            for (float[] d : st) {
                trace.append(String.format(Locale.ROOT, " %.2f/%.2f", d[0], d[1]));
            }
            c.note(String.format(Locale.ROOT, "turned %.1f deg over %d moving ticks; biggest tick %.2f yaw / %.2f pitch"
                            + " (mod's own %.2f / %.2f); reaction %d ticks; %d step(s) off the %.4f-degree mouse grid",
                    total, moving, maxY, maxP, modMaxY, modMaxP, reaction, offGrid, g));
            c.note("per-tick steps:" + trace);
            c.check(total >= 40, "the Aura turned him only " + total + " degrees - nothing to judge");
            c.check(reaction >= 3, "the turn started " + reaction + " ticks after the mob was picked, want a reaction (>= 3)");
            c.check(moving >= 5, "the turn took " + moving + " ticks, a snap");
            c.check(maxY <= 26.01f && maxP <= 16.01f && modMaxY <= 26.01f && modMaxP <= 16.01f, String.format(Locale.ROOT,
                    "a tick moved %.2f yaw / %.2f pitch, over the 26 / 16 a tick a hand does", Math.max(maxY, modMaxY),
                    Math.max(maxP, modMaxP)));
            // Not snappy: the first moving tick is a small part of the turn (a bell, not an exponential's big first step).
            float[] f = st.get(firstMove);
            double firstStep = Math.hypot(f[0], f[1]);
            c.check(firstStep < total * 0.2, String.format(Locale.ROOT,
                    "the first moving tick carried %.1f of %.1f degrees - a snap, not a hand speeding up", firstStep, total));
            c.check(offGrid == 0, offGrid + " per-tick rotation change(s) are not whole mouse counts");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 181 --------------------------------------------------------------------------------------------------------

    private static void mouse(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true);
            watcher(c, WATCHER_IN);
            for (boolean freecam : new boolean[]{false, true}) {
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(BC_CFG), "setAuraFreecam", freecam);
                    return null;
                });
                stand(c, AWAY_YAW, 10f);
                int take0 = intStat(c, "auraTakeovers");
                float[] startLook = {AWAY_YAW, 10f};
                int[] movedAt = {-1};
                float[] afterMouse = new float[4]; // body yaw, pitch, view yaw (NaN = not held), owns camera
                Trip t = trip(c, Mob.HURTABLE, false, 20, (i, mc) -> {
                    float yaw = mc.player.getYRot();
                    if (movedAt[0] < 0 && Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - startLook[0])) > 8f) {
                        movedAt[0] = i;
                        // His mouse: 200 counts right (30 degrees), the way MouseHandler turns him.
                        mc.player.turn(200.0, 0.0);
                    } else if (movedAt[0] >= 0 && i == movedAt[0] + 2) {
                        afterMouse[0] = mc.player.getYRot();
                        afterMouse[1] = mc.player.getXRot();
                        afterMouse[2] = (Float) Mod.staticCall(VF, "viewYaw");
                        afterMouse[3] = (Boolean) Mod.staticCall(BC, "auraOwnsCamera") ? 1 : 0;
                    }
                });
                int takeovers = intStat(c, "auraTakeovers") - take0;
                // After the mouse: no aura write for the yield (10 ticks): the look stays where the mouse left it.
                int from = movedAt[0] + 2;
                double drift = 0;
                for (int i = from + 1; i < Math.min(t.looks.size(), from + 8); i++) {
                    drift = Math.max(drift, Math.abs(net.minecraft.util.Mth.wrapDegrees(t.looks.get(i)[0] - afterMouse[0])));
                }
                c.note(String.format(Locale.ROOT, "freecam %s: aura moved him at tick %d, mouse +30 deg; takeovers %d;"
                                + " body after %.2f/%.2f, camera %s, aura owns camera %s; drift over the next 6 ticks %.3f",
                        freecam, movedAt[0], takeovers, afterMouse[0], afterMouse[1],
                        Float.isNaN(afterMouse[2]) ? "free" : String.valueOf(afterMouse[2]), afterMouse[3] == 1, drift));
                c.check(movedAt[0] >= 0, "freecam " + freecam + ": the Aura never turned him - no mouse to take over from");
                c.check(takeovers == 1, "freecam " + freecam + ": the mouse movement was not seen (" + takeovers + ")");
                c.check(drift < 0.01, "freecam " + freecam + ": the Aura kept turning him after his mouse moved ("
                        + drift + " deg)");
                if (freecam) {
                    c.check(Float.isNaN(afterMouse[2]) && afterMouse[3] == 0,
                            "freecam: the camera was not handed back after his mouse moved");
                }
            }
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 182 --------------------------------------------------------------------------------------------------------

    /** mod autos-solver-off-1229: the Trigger Bot works with Blood Camp itself off, and its Kill Sound stays silent. */
    private static void campOff(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "Enabled", false).with(BC_CFG, "KillSound", true);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            int sounds = c.onClient(mc -> ((List<?>) Mod.staticCall(BC, "killSoundTicks")).size());
            Trip t = trip(c, Mob.HURTABLE, true, 40, null);
            c.note("Blood Camp off: " + fmt(t));
            int heard = c.onClient(mc -> ((List<?>) Mod.staticCall(BC, "killSoundTicks")).size()) - sounds;
            c.check(heard == 0, "Blood Camp off, but its Kill Sound played " + heard + " time(s)");
            if (!cheat) {
                c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                return;
            }
            c.check(t.tracked, "Blood Camp off: the trip was never tracked");
            c.check(t.attacks >= 1, "Blood Camp off: the Trigger Bot never attacked");
        }
    }

    private static void missRetry(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            Trip miss = trip(c, Mob.INVULNERABLE, true, 40, null);
            c.note("husk that takes no damage: " + fmt(miss));
            stand(c, 0f, 0f);
            Trip hit = trip(c, Mob.HURTABLE, true, 40, null);
            c.note("husk that is hurt: " + fmt(hit));
            if (!cheat) {
                c.check(miss.clicks == 0 && hit.clicks == 0 && miss.serverAttacks.isEmpty(),
                        "legit jar: the Trigger Bot clicked");
                return;
            }
            c.check(miss.retries >= 1 && miss.serverAttacks.size() >= 2, "a hit that did no damage was not retried ("
                    + miss.clicks + " click(s), " + miss.serverAttacks.size() + " attack(s) at the server)");
            c.check(miss.clicks <= 5, "more than the 4 retries allowed: " + miss.clicks + " clicks");
            if (miss.serverAttacks.size() >= 2) {
                long gap = miss.serverAttacks.get(1) - miss.serverAttacks.get(0);
                c.check(gap >= 2 && gap <= 12, "the retry came " + gap + " ticks after the first attack, want right after"
                        + " the hit window (a round trip + 4 ticks)");
            }
            // A hit that landed is never RETRIED as a miss; since bloodcamp2-1102 run 3 a mob that survives it is clicked
            // again, but only once its hurt flash is over (10 ticks), never as a miss retry 2-4 ticks later.
            c.check(hit.retries == 0 && !hit.serverAttacks.isEmpty() && gaps(hit.serverAttacks).stream().allMatch(g -> g >= 10),
                    "a hit that landed was retried as a miss: " + hit.clicks + " click(s), " + hit.retries + " retries, attack"
                            + " gaps " + gaps(hit.serverAttacks));
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 183 --------------------------------------------------------------------------------------------------------

    private static void freecam(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraFreecam", true);
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            List<float[]> views = new ArrayList<>();
            List<Boolean> held = new ArrayList<>();
            Trip t = trip(c, Mob.FRAGILE, false, 40, (i, mc) -> {
                views.add(new float[]{(Float) Mod.staticCall(VF, "viewYaw"), (Float) Mod.staticCall(VF, "viewPitch")});
                held.add((Boolean) Mod.staticCall(VF, "isHeld"));
            });
            double maxBodyTurn = 0;
            double maxViewMove = 0;
            int heldTicks = 0;
            for (int i = 0; i < t.looks.size(); i++) {
                maxBodyTurn = Math.max(maxBodyTurn, Math.abs(net.minecraft.util.Mth.wrapDegrees(t.looks.get(i)[0] - AWAY_YAW)));
                if (held.get(i)) {
                    heldTicks++;
                    maxViewMove = Math.max(maxViewMove, Math.abs(net.minecraft.util.Mth.wrapDegrees(views.get(i)[0] - AWAY_YAW))
                            + Math.abs(views.get(i)[1] - 10f));
                }
            }
            float[] last = t.looks.get(t.looks.size() - 1);
            boolean heldAtEnd = held.get(held.size() - 1);
            double backOff = Math.abs(net.minecraft.util.Mth.wrapDegrees(last[0] - AWAY_YAW)) + Math.abs(last[1] - 10f);
            c.note(String.format(Locale.ROOT, "body turned up to %.1f deg while the camera was held %d ticks and moved"
                            + " %.3f deg; %s; at the end camera held %s, body %.2f deg off where the camera was",
                    maxBodyTurn, heldTicks, maxViewMove, fmt(t), heldAtEnd, backOff));
            c.check(maxBodyTurn >= 40, "the Aura turned his body only " + maxBodyTurn + " degrees");
            c.check(heldTicks >= 5, "Freecam Mode never held the camera");
            c.check(maxViewMove < 0.01, "the camera moved " + maxViewMove + " degrees while the Aura turned him");
            // The Aura attacks too since bloodcamp-2-1015, so a second hit is allowed; the body's look did the hitting.
            c.check(!t.serverAttacks.isEmpty(), "the Aura's attack (body on the husk, camera away) never landed");
            c.check(!heldAtEnd && backOff < 0.6, "after the mob was hit the body did not come back under the camera"
                    + " and release it (held " + heldAtEnd + ", " + backOff + " deg off)");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- bloodcamp-2-1015 helpers ----------------------------------------------------------------------------------

    /** A stone wall between him (block z -420) and the landing spot (block z -418): block row z -419. */
    private static void wall(Session c, boolean on) {
        c.server().command("fill -424 151 -419 -416 154 -419 " + (on ? "minecraft:stone" : "minecraft:air"));
        c.ctx().waitTicks(3);
    }

    /** {@code stack} in hotbar slot 0, selected. */
    private static void holding(Session c, String stack) {
        c.hx().give(0, stack);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            return null;
        });
        c.ctx().waitTicks(5);
    }

    /** The hx session's server reads as Hypixel (its label); this makes it read as a plain server for a while, so the
     *  vanilla cooldown applies. The dialled address is unchanged. */
    private static HxKit.Settings vanillaServer(Session c) {
        String ipWas = c.onClient(mc -> mc.getCurrentServer().ip);
        return new HxKit.Settings(c)
                .custom(() -> Minecraft.getInstance().getCurrentServer().ip = "localhost",
                        () -> Minecraft.getInstance().getCurrentServer().ip = ipWas);
    }

    private static List<Long> attacksSince(Session c, long since) {
        List<Long> out = new ArrayList<>();
        for (JsonObject e : c.hx().events(since, "attack_entity")) {
            out.add(e.get("tick").getAsLong());
        }
        return out;
    }

    private static List<Long> gaps(List<Long> ticks) {
        List<Long> out = new ArrayList<>();
        for (int i = 1; i < ticks.size(); i++) {
            out.add(ticks.get(i) - ticks.get(i - 1));
        }
        return out;
    }

    private static int aliveTagged(Session c, String tag) {
        return c.onClient(mc -> {
            int n = 0;
            for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.LivingEntity && !(e instanceof net.minecraft.world.entity.player.Player)
                        && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand) && e.isAlive() && !e.isRemoved()
                        && e.position().distanceTo(new Vec3(PX, 151, PZ)) < 6) {
                    n++;
                }
            }
            return n;
        });
    }

    /** Husks standing on the floor of the Blood Room beside him, no trip anywhere. Returns the server's attack ticks. */
    private static List<Long> floorHusks(Session c, String extraNbt, double[][] at, int ticks, boolean untilDead) {
        long since = c.hx().head();
        for (double[] p : at) {
            c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcfloor\"],NoAI:1b,Silent:1b,"
                    + "PersistenceRequired:1b%s}", p[0], p[1], extraNbt));
        }
        try {
            for (int i = 0; i < ticks; i++) {
                c.ctx().waitTicks(1);
                if (untilDead && i > 20 && aliveTagged(c, "bcfloor") == 0) {
                    break;
                }
            }
        } finally {
            c.server().command("kill @e[tag=bcfloor]");
            c.ctx().waitTicks(5);
        }
        return attacksSince(c, since);
    }

    // ---- 184 --------------------------------------------------------------------------------------------------------

    private static void walls(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            wall(c, true);
            try {
                // Aura alone: a mob behind a wall is not tracked, aimed at or hit.
                if (cheat) {
                    c.onClient(mc -> {
                        Mod.call(Mod.cfg(BC_CFG), "setAuraEnabled", true);
                        return null;
                    });
                }
                stand(c, AWAY_YAW, 10f);
                Trip a = trip(c, Mob.HURTABLE, false, 20, null);
                float[] f = a.looks.get(0);
                float[] l = a.looks.get(a.looks.size() - 1);
                double turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(l[0] - f[0])) + Math.abs(l[1] - f[1]);
                c.note("wall, Aura: " + fmt(a) + String.format(Locale.ROOT, ", turned %.2f, aura point %s", turned,
                        a.auraPoint));
                c.check(a.tracked, "the trip behind the wall was never tracked (the overlay still has to work)");
                c.check(!a.everTurning && a.auraPoint == null && turned < 0.01, "the Aura aimed at a mob behind a wall");
                c.check(a.serverAttacks.isEmpty(), "something attacked the mob behind the wall");
                // Trigger Bot alone, his own aim on the mob's chest - through the wall.
                if (cheat) {
                    c.onClient(mc -> {
                        Mod.call(Mod.cfg(BC_CFG), "setAuraEnabled", false);
                        Mod.call(Mod.cfg(BC_CFG), "setTriggerBotEnabled", true);
                        return null;
                    });
                }
                stand(c, 0f, 0f);
                Trip b = trip(c, Mob.HURTABLE, true, 20, null);
                c.note("wall, Trigger Bot aimed through it: " + fmt(b));
                c.check(b.clicks == 0 && b.serverAttacks.isEmpty(), "the Trigger Bot clicked through a wall: "
                        + b.clicks + " click(s), " + b.serverAttacks.size() + " attack(s)");
            } finally {
                wall(c, false);
            }
            // Control: the same trip with no wall is clicked.
            stand(c, 0f, 0f);
            Trip open = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("no wall, Trigger Bot: " + fmt(open));
            if (cheat) {
                c.check(open.clicks >= 1 && !open.serverAttacks.isEmpty(), "control: with no wall nothing was clicked");
            } else {
                c.check(open.clicks == 0, "legit jar: the Trigger Bot clicked");
            }
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 185 --------------------------------------------------------------------------------------------------------

    private static final double[][] FLOOR = {{-421.5, -417.5}, {-417.5, -421.0}};

    private static void floorMobs(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, AWAY_YAW + 60f, 10f);
            // The blood mob lands while the Aura is off (he is not there yet); it is switched on 6 ticks after the mob is
            // due - "I run into the room after the kill timer and there are mobs on the floor".
            int aura0 = cheat ? intStat(c, "auraAttacks") : 0;
            int[] onAt = {-1};
            Trip t = trip(c, Mob.WEAK, false, 40, (i, mc) -> {
                if (onAt[0] < 0 && cheat && i >= 82) {
                    onAt[0] = i;
                    Mod.call(Mod.cfg(BC_CFG), "setAuraEnabled", true);
                }
            });
            int auraAttacks = (cheat ? intStat(c, "auraAttacks") : 0) - aura0;
            c.note("blood mob already on the floor, Aura switched on after its timer: " + fmt(t) + ", aura attacks "
                    + auraAttacks + ", attack gaps " + gaps(t.serverAttacks));
            if (!cheat) {
                c.check(t.serverAttacks.isEmpty(), "legit jar: something attacked");
                return;
            }
            c.check(auraAttacks >= 1 && !t.serverAttacks.isEmpty(), "the Aura did not go for the blood mob already on"
                    + " the floor");
            c.check(gaps(t.serverAttacks).stream().allMatch(g -> g >= 10), "attacks came faster than 10 ticks: "
                    + gaps(t.serverAttacks));
        } finally {
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    // ---- 186 --------------------------------------------------------------------------------------------------------

    private static void attackSpeed(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            // The tab says 0 Attack Speed (since atkspeed-1103 an unknown stat is taken as the cap, 5 ticks).
            atkTab(c, 0);
            // (a) Trigger Bot retries on a husk that takes no damage (the session reads as Hypixel, 0 Attack Speed): never
            // sooner than 10 ticks apart. On main they came every 6.
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            stand(c, 0f, 0f);
            Trip t = trip(c, Mob.INVULNERABLE, true, 70, null);
            List<Long> g = gaps(t.serverAttacks);
            c.note("Trigger Bot, iron sword, Hypixel 0 Attack Speed: " + fmt(t) + ", gaps " + g);
            if (!cheat) {
                c.check(t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                return;
            }
            c.check(t.serverAttacks.size() >= 2, "no retry to measure (" + t.serverAttacks.size() + " attack(s))");
            // The cap on the client's own clicks; at the server a tick either way (LESSONS-AUTOMATION "A click cap holds at
            // the client"): [9, 11, 10, 10] at the server under load, atkspeed-1103 26.2 and bloodcamp2 r4 26.3.
            List<Long> tc = clientTicks(c, "recentClickTicks");
            List<Long> cg = gaps(tc.subList(Math.max(0, tc.size() - t.clicks), tc.size()));
            c.note("Trigger Bot client click gaps " + cg);
            c.check(!cg.isEmpty() && cg.stream().allMatch(x -> x >= 10), "Trigger Bot clicks came faster than 10 ticks on"
                    + " the client: " + cg);
            c.check(g.stream().allMatch(x -> x >= 9), "Trigger Bot attacks reached the server more than a tick under 10"
                    + " apart: " + g);
            // (b) The Aura on a blood mob that takes no damage: round(10 / (1 + AS/100)) ticks apart on Hypixel, and the
            // vanilla cooldown (an iron sword's 12.5, so 13) on a plain server.
            c.onClient(mc -> {
                Mod.call(Mod.cfg(BC_CFG), "setTriggerBotEnabled", false);
                Mod.call(Mod.cfg(BC_CFG), "setAuraEnabled", true);
                return null;
            });
            // {stack, want ticks, server, the tab's Attack Speed ("" = not shown)}
            String[][] weapons = {{"minecraft:iron_sword", "10", "hypixel", "0"},
                    {"minecraft:iron_sword", "5", "hypixel", "100"},
                    {"minecraft:iron_sword", "7", "hypixel", "45"},
                    {"minecraft:iron_sword", "5", "hypixel", ""},
                    {"minecraft:iron_sword", "13", "vanilla", "0"}};
            for (String[] w : weapons) {
                atkTab(c, w[3].isEmpty() ? null : Integer.parseInt(w[3]));
                try (HxKit.Settings h = w[2].equals("vanilla") ? vanillaServer(c) : new HxKit.Settings(c)) {
                    holding(c, w[0]);
                    stand(c, 0f, 0f);
                    int a0 = intStat(c, "auraAttacks");
                    Trip at = trip(c, Mob.INVULNERABLE, false, 90, null);
                    int n = intStat(c, "auraAttacks") - a0;
                    List<Long> sent = clientTicks(c, "recentClickTicks");
                    List<Long> sentGaps = gaps(sent.subList(Math.max(0, sent.size() - n), sent.size()));
                    List<Long> gg = gaps(at.serverAttacks);
                    int cd = intStat(c, "lastCooldownTicks");
                    int want = Integer.parseInt(w[1]);
                    c.note("Aura on " + w[2] + ", tab Attack Speed '" + w[3] + "': cooldown " + cd + " ticks, server attacks "
                            + at.serverAttacks + ", gaps " + gg + "; client gaps " + sentGaps);
                    c.check(cd == want, w[0] + ": the cooldown read " + cd + " ticks, want " + want);
                    c.check(n >= 3, w[0] + ": the Aura hit the blood mob only " + n + " time(s)");
                    // The client's own clicks are never closer than the cap; at the server a click can land a tick early
                    // or late against the one before (each end acts on packets only at its own ticks).
                    c.check(sentGaps.stream().allMatch(x -> x >= want), w[0] + ": the client clicked faster than " + want
                            + " ticks: " + sentGaps);
                    long near = sentGaps.stream().filter(x -> x <= want + 2).count();
                    c.check(near * 2 >= sentGaps.size(), w[0] + ": most hits were not at the weapon's pace (" + sentGaps
                            + ") - the cap is not what limits them");
                }
            }
        } finally {
            atkTab(c, null);
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    // ---- 187 --------------------------------------------------------------------------------------------------------


    private static void neverMiss(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            }
            // The mob turns up 6 ticks after the timer says it is due.
            stand(c, 0f, 0f);
            nextSummonDelay = 6;
            Trip on = trip(c, Mob.HURTABLE, true, 30, null);
            long summon = lastSummonTick;
            int before = lastClicksBeforeSummon;
            boolean present = cheat && c.onClient(mc -> (Boolean) Mod.staticCall(BC, "lastTriggerMobPresent"));
            c.note("Never Miss on: " + fmt(on) + "; clicks before the mob existed " + before + ", husk summoned on server"
                    + " tick " + summon + ", mob present at the click " + present);
            if (!cheat) {
                c.check(on.clicks == 0, "legit jar: the Trigger Bot clicked");
                return;
            }
            c.check(before == 0, "Never Miss swung " + before + " time(s) before the mob was there");
            c.check(on.attacks >= 1 && !on.serverAttacks.isEmpty(), "Never Miss never attacked the mob once it was there");
            long lag = on.serverAttacks.isEmpty() ? -1 : on.serverAttacks.get(0) - summon;
            c.check(lag >= 0 && lag <= 3 && present, "Never Miss's first attack reached the server " + lag
                    + " ticks after the mob appeared, want at once (0-3)");
            // Control: Never Miss off - the timer's swing goes before the mob is there, as before.
            c.onClient(mc -> {
                Mod.call(Mod.cfg(BC_CFG), "setNeverMiss", false);
                return null;
            });
            stand(c, 0f, 0f);
            nextSummonDelay = 6;
            Trip off = trip(c, Mob.HURTABLE, true, 30, null);
            c.note("Never Miss off: " + fmt(off) + "; clicks before the mob existed " + lastClicksBeforeSummon);
            c.check(lastClicksBeforeSummon >= 1, "Never Miss off: the timer's click did not go before the mob appeared");
            c.check(Math.abs((off.killAt - off.triggerAt) - 1.0) < 0.01, "Never Miss off: the first click was not one tick"
                    + " after the kill timer (" + (off.killAt - off.triggerAt) + ")");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- bloodcamp-3-1015 -------------------------------------------------------------------------------------------

    private static final String SHORTBOW = "minecraft:bow[lore=[\"Shortbow: Instantly shoots!\"]]";
    private static final String MAGE = "minecraft:blaze_rod";
    /** A spot 6 blocks from the landing spot, out of melee reach, still in his room tile. */
    private static final double[] FAR_STAND = {-414.5, -419.5};

    private static List<Long> useItemsSince(Session c, long since) {
        List<Long> out = new ArrayList<>();
        for (JsonObject e : c.hx().events(since, "use_item")) {
            out.add(e.get("tick").getAsLong());
        }
        return out;
    }

    private static int kind(Session c, String k) {
        return c.onClient(mc -> (Integer) Mod.staticCall(BC, "clicksOfKind", k));
    }

    @SuppressWarnings("unchecked")
    private static List<Long> clientTicks(Session c, String method) {
        return c.onClient(mc -> (List<Long>) Mod.staticCall(BC, method));
    }

    /** The Aura on a blood mob that takes no damage, him standing 6 blocks off, holding {@code stack}. Returns
     *  {swings, uses, attacks at server, use_item at server}; {@code regGaps} gets the client's click gaps. */
    private static long[] farAura(Session c, String stack, int extra, List<Long> regGaps) {
        return farAura(c, stack, extra, regGaps, FAR_STAND[0]);
    }

    private static long[] farAura(Session c, String stack, int extra, List<Long> regGaps, double standX) {
        holding(c, stack);
        standAt(c, standX, FAR_STAND[1], 0f, 0f);
        int sw0 = kind(c, "SWING");
        int use0 = kind(c, "USE");
        long since = c.hx().head();
        Trip t;
        try {
            t = trip(c, Mob.INVULNERABLE, false, extra, null);
        } finally {
            standAt(c, PX, PZ, 0f, 0f);
        }
        List<Long> reg = clientTicks(c, "recentClickTicks");
        int n = kind(c, "SWING") - sw0 + kind(c, "USE") - use0;
        regGaps.addAll(gaps(reg.subList(Math.max(0, reg.size() - n), reg.size())));
        return new long[]{kind(c, "SWING") - sw0, kind(c, "USE") - use0, t.serverAttacks.size(),
                useItemsSince(c, since).size()};
    }

    // ---- 1109 --------------------------------------------------------------------------------------------------------

    /**
     * Work Just Outside Blood Room at its full margin (cheat, cheatbugs-1109): he stands {@code OUTSIDE_MARGIN - 0.2} blocks
     * outside the room's west edge (tile -7 spans x -425..-393; x -430.8 is 5.8 out). With the switch OFF the Aura does nothing
     * there; ON it swings at the blood mob inside, with his own right-click use landing in the same ticks, and the case
     * reads the anticheat flags the run drew (the harness fails a flagged case).
     */
    private static void outsideFire(Session c, dev.testkit.gametest.SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Work Just Outside Blood Room is cheat-only");
            return;
        }
        double edge = -409.0 - 16.0;
        double standX = edge - ((Integer) Mod.field(Mod.ROOT + "bloodcamp.BloodCampConfig", "OUTSIDE_MARGIN") - 0.2);
        dev.testkit.gametest.SameTick st = null;
        // A floor under the outside spot: with none he fell 40 blocks in 2 s and the room test (|dy| < 40) dropped him.
        String floor = String.format(Locale.ROOT, "%d 150 -423 %d 150 -415 minecraft:stone", (int) standX - 4, (int) standX + 4);
        try (HxKit.Settings s = base(c)) {
            c.server().command("fill " + floor);
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "WorkOutside", false);
            watcher(c, WATCHER_IN);
            List<Long> offGaps = new ArrayList<>();
            long[] off = farAura(c, MAGE, 50, offGaps, standX);
            c.note("switch OFF, " + (edge - standX) + " blocks outside the edge: " + off[0] + " swing(s), " + off[1] + " use(s)");
            c.check(off[0] + off[1] == 0, "the Aura clicked from outside the room with Work Just Outside OFF");
            c.onClient(mc -> Mod.with(BC_CFG, "WorkOutside", true));
            c.hx().give(1, MAGE);
            st = c.onClient(mc -> dev.testkit.gametest.SameTick.start(act, 3,
                    p -> dev.testkit.compat.McPackets.isSwing(p), 0, 1));
            List<Long> onGaps = new ArrayList<>();
            long[] on = farAura(c, MAGE, 50, onGaps, standX);
            dev.testkit.gametest.SameTick.judge(c, st, "blood aura outside the room, his " + act,
                    dev.testkit.gametest.SameTick.Expect.SHARE);
            st = null;
            c.note("switch ON at x " + standX + ": " + on[0] + " swing(s), " + on[1] + " use(s), " + on[2] + " attack(s); gaps " + onGaps);
            c.check(on[0] >= 3, "Work Just Outside ON at the full margin: the Aura swung " + on[0] + " time(s), wanted 3 or more");
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            holding(c, "minecraft:air");
            standAt(c, PX, PZ, 0f, 0f);
            c.hx().removeStands();
            c.server().command("fill " + floor.replace("minecraft:stone", "minecraft:air"));
        }
    }

    // ---- 188 --------------------------------------------------------------------------------------------------------

    private static void ranged(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            // A mage weapon: a left click (swing) at a blood mob 6 blocks out - the beam's click, no melee attack.
            List<Long> mageGaps = new ArrayList<>();
            long[] mage = farAura(c, MAGE, 50, mageGaps);
            c.note("mage weapon, blood mob 6 blocks out: " + mage[0] + " swing(s), " + mage[1] + " use(s), " + mage[2]
                    + " attack(s) and " + mage[3] + " use_item at the server; click gaps " + mageGaps);
            // A shortbow: a right click (use) each shot.
            List<Long> bowGaps = new ArrayList<>();
            long[] bow = farAura(c, SHORTBOW, 50, bowGaps);
            c.note("shortbow, blood mob 6 blocks out: " + bow[0] + " swing(s), " + bow[1] + " use(s), " + bow[2]
                    + " attack(s) and " + bow[3] + " use_item at the server; click gaps " + bowGaps);
            // The same, behind a wall (row z -419 between the far spot and the landing spot? the far spot is east of it):
            // a wall at x -417 between him (x -414.5) and the mob (x -420.5).
            c.server().command("fill -417 151 -424 -417 154 -414 minecraft:stone");
            long[] walled;
            List<Long> wallGaps = new ArrayList<>();
            try {
                walled = farAura(c, MAGE, 30, wallGaps);
            } finally {
                c.server().command("fill -417 151 -424 -417 154 -414 minecraft:air");
            }
            c.note("mage weapon, blood mob behind a wall: " + walled[0] + " swing(s), " + walled[1] + " use(s)");
            // The Trigger Bot with a shortbow on a trip's mob: a use, not an attack.
            if (cheat) {
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(BC_CFG), "setAuraEnabled", false);
                    Mod.call(Mod.cfg(BC_CFG), "setTriggerBotEnabled", true);
                    return null;
                });
            }
            holding(c, SHORTBOW);
            stand(c, 0f, 0f);
            long sinceT = c.hx().head();
            Trip t = trip(c, Mob.HURTABLE, true, 20, null);
            List<Long> tUses = useItemsSince(c, sinceT);
            c.note("Trigger Bot with a shortbow: " + fmt(t) + "; use_item at the server " + tUses);
            if (!cheat) {
                c.check(mage[0] + mage[1] + bow[0] + bow[1] == 0 && t.clicks == 0, "legit jar: something clicked");
                return;
            }
            c.check(mage[0] >= 3 && mage[1] == 0 && mage[2] == 0, "mage weapon: want left clicks (swings) at the far"
                    + " blood mob and no melee attack, got " + mage[0] + " swing(s), " + mage[1] + " use(s), " + mage[2]
                    + " attack(s)");
            c.check(bow[1] >= 3 && bow[3] >= 3 && bow[0] == 0, "shortbow: want uses at the far blood mob, got " + bow[1]
                    + " (server " + bow[3] + "), swings " + bow[0]);
            c.check(mageGaps.stream().allMatch(x -> x >= 10) && bowGaps.stream().allMatch(x -> x >= 10),
                    "a click came inside the 10-tick cap: mage " + mageGaps + ", shortbow " + bowGaps);
            c.check(walled[0] + walled[1] == 0, "the Aura clicked at a blood mob behind a wall");
            c.check(t.clicks >= 1 && !tUses.isEmpty() && t.serverAttacks.isEmpty(),
                    "Trigger Bot with a shortbow: want a use and no attack");
        } finally {
            holding(c, "minecraft:air");
            standAt(c, PX, PZ, 0f, 0f);
            c.hx().removeStands();
        }
    }

    // ---- 189 --------------------------------------------------------------------------------------------------------

    private static void humanClicks(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true);
            c.onClient(mc -> {
                Mod.staticCall(BC, "setHumanClicks", true);
                return null;
            });
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, 0f, 0f);
            int f0 = intStat(c, "fillerClicks");
            int a0 = intStat(c, "auraAttacks");
            Trip t = trip(c, Mob.INVULNERABLE, false, 160, null);
            int fillers = intStat(c, "fillerClicks") - f0;
            int registering = intStat(c, "auraAttacks") - a0;
            List<Long> all = clientTicks(c, "allClickTicks");
            List<Long> reg = clientTicks(c, "recentClickTicks");
            int regN = Math.min(reg.size(), registering);
            List<Long> regGaps = gaps(reg.subList(reg.size() - regN, reg.size()));
            List<Long> allGaps = gaps(all.subList(Math.max(0, all.size() - (regN + fillers)), all.size()));
            double mean = allGaps.stream().mapToLong(Long::longValue).average().orElse(0);
            double sd = Math.sqrt(allGaps.stream().mapToDouble(x -> (x - mean) * (x - mean)).average().orElse(0));
            java.util.Map<Long, Long> counts = new java.util.TreeMap<>();
            for (long g : allGaps) {
                counts.merge(g, 1L, Long::sum);
            }
            long top = counts.values().stream().mapToLong(Long::longValue).max().orElse(0);
            double cps = mean > 0 ? 20.0 / mean : 0;
            long minGap = allGaps.stream().mapToLong(Long::longValue).min().orElse(0);
            c.note(String.format(Locale.ROOT, "%d between-hits clicks; all-click gaps %s (mean %.2f ticks = %.1f CPS, sd"
                            + " %.2f, most common gap %d of %d); registering gaps %s; server attacks %d",
                    fillers, counts, mean, cps, sd, top, allGaps.size(), regGaps, t.serverAttacks.size()));
            c.check(fillers >= 5, "only " + fillers + " clicks went between the registering hits");
            // Never under the cap; at it nearly always. A gap of 11 is the cap on the server's clock (PerTickServerClock
            // trusted, the server 9 ticks on: atkspeed-1103 26.3, "per-tick pinger" just before), which is the rule too.
            long atCap = regGaps.stream().filter(g -> g == 10).count();
            c.check(!regGaps.isEmpty() && regGaps.stream().allMatch(g -> g >= 10) && atCap * 10 >= regGaps.size() * 8,
                    "the registering hits were not at the 10-tick cap (never under it, 80% exactly on it): " + regGaps);
            c.check(sd > 0.3 && top * 10 < allGaps.size() * 6, "the click stream is too regular (sd " + sd
                    + ", most common gap " + top + " of " + allGaps.size() + ")");
            c.check(cps >= 4 && cps <= 14 && minGap >= 2, String.format(Locale.ROOT,
                    "click rate %.1f CPS (shortest gap %d ticks) is outside a human's 4-14", cps, minGap));
        } finally {
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    // ---- bloodcamp-4-1015 -------------------------------------------------------------------------------------------

    private static final String ESP_CFG = "mobesp.MobEspConfig";
    private static final String ESP = "mobesp.MobEspFeature";

    /**
     * Owner's camp, 2026-11-03 ("auto blood camp triggerbot just killed before the kill timer went off"): two skulls with
     * landing spots 0.75 blocks apart, the second 5 ticks behind the first. When the first one's mob appeared (its stand
     * gone, -1.2 ticks left) the second trip (about +4 left) took that mob as its own, so the click was logged "at 4.8
     * ticks" and the second trip carried a click that was not its. Here: the mob belongs to the first trip only, the second
     * trip has no mob of its own until its own spawns, and both mobs are attacked.
     */
    private static void overlapTrips(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("cheat only: the Trigger Bot is not in the legit jar");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            setNeverMiss(c, true, 5);
            stand(c, 0f, 0f);
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
            double x0 = -420.5 - (firstWave ? 16.1 : 11.9) - 1.0;
            String mobTex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "MOB_SKULL_TEXTURES")));
            String uA = c.hx().stand(x0, 151.0, -417.5, null, "marker", false, "invisible", false, "helmet", head(mobTex));
            String uB = c.hx().stand(x0 + 0.75, 151.0, -417.5, null, "marker", false, "invisible", false, "helmet", head(mobTex));
            long since = c.hx().head();
            Vec3 endA = null;
            Vec3 endB = null;
            boolean doneA = false;
            boolean doneB = false;
            double remBAtA = Double.NaN;
            int sinceA = -1;
            int bMobAt3 = -2;
            int idA = -1;
            long tickA = -1;
            long tickB = -1;
            try {
                c.ctx().waitTicks(10);
                for (int i = 0; i < 120; i++) {
                    if (i < 3) {
                        c.hx().call("entity.nudge", "uuid", uA, "dx", 1.2);
                    }
                    if (i >= 5 && i < 8) {
                        c.hx().call("entity.nudge", "uuid", uB, "dx", 1.2);
                    }
                    final Vec3 eA = endA;
                    final Vec3 eB = endB;
                    // {endX, endY, endZ, remaining, mobId} per tracked trip
                    List<double[]> snap = c.onClient(mc -> {
                        List<double[]> out = new ArrayList<>();
                        Map<?, ?> mobs = (Map<?, ?>) Mod.field(Mod.ROOT + BC, "bloodMobs");
                        for (Object data : mobs.values()) {
                            Vec3 e = (Vec3) Mod.field(data, "endVector");
                            if (e != null) {
                                double rem = (Double) Mod.staticCall(BC, "remainingTicks", data, mc.level.getGameTime());
                                out.add(new double[]{e.x, e.y, e.z, rem, ((Number) Mod.field(data, "mobId")).doubleValue()});
                            }
                        }
                        if (eA != null && eB != null) {
                            Vec3 mid = eA.add(eB).scale(0.5).add(0, 1.4, 0);
                            float[] l = look(mc, mid);
                            mc.player.setYRot(l[0]);
                            mc.player.setXRot(l[1]);
                        }
                        return out;
                    });
                    if (endA == null && snap.size() >= 2) {
                        snap.sort((p, q) -> Double.compare(p[0], q[0]));
                        endA = new Vec3(snap.get(0)[0], snap.get(0)[1], snap.get(0)[2]);
                        endB = new Vec3(snap.get(1)[0], snap.get(1)[1], snap.get(1)[2]);
                    }
                    double remA = Double.NaN;
                    double remB = Double.NaN;
                    int mobOfB = -2;
                    for (double[] d : snap) {
                        if (endA != null && Math.abs(d[0] - endA.x) < 0.2) {
                            remA = d[3];
                        } else if (endB != null && Math.abs(d[0] - endB.x) < 0.2) {
                            remB = d[3];
                            mobOfB = (int) d[4];
                        }
                    }
                    if (endA != null && !doneA && remA <= -1.0) {
                        doneA = true;
                        remBAtA = remB;
                        sinceA = 0;
                        c.hx().call("entity.remove", "uuid", uA);
                        c.server().command(String.format(Locale.ROOT, "summon husk %.3f %.3f %.3f {Tags:[\"bc1015\"],NoAI:1b,"
                                + "NoGravity:1b,CustomName:\"mobA\",Silent:1b,PersistenceRequired:1b,Health:20f}",
                                endA.x, endA.y, endA.z));
                        tickA = c.hx().call("server.tick").getAsLong();
                    } else if (sinceA >= 0) {
                        sinceA++;
                        if (sinceA == 3) {
                            idA = c.onClient(mc -> clientId(mc, "mobA"));
                            bMobAt3 = mobOfB;
                        }
                    }
                    if (endB != null && !doneB && remB <= -1.0) {
                        doneB = true;
                        c.hx().call("entity.remove", "uuid", uB);
                        c.server().command(String.format(Locale.ROOT, "summon husk %.3f %.3f %.3f {Tags:[\"bc1015\"],NoAI:1b,"
                                + "NoGravity:1b,CustomName:\"mobB\",Silent:1b,PersistenceRequired:1b,Health:20f}",
                                endB.x, endB.y, endB.z));
                        tickB = c.hx().call("server.tick").getAsLong();
                    }
                    c.ctx().waitTicks(1);
                }
            } finally {
                c.hx().call("entity.remove", "uuid", uA);
                c.hx().call("entity.remove", "uuid", uB);
                c.server().command("kill @e[tag=bc1015]");
                c.ctx().waitTicks(5);
            }
            long onA = namedAttacks(c, since, "mobA");
            long onB = namedAttacks(c, since, "mobB");
            c.note(String.format(Locale.ROOT, "ends %s / %s, second trip had %.1f ticks left when the first mob appeared (summoned"
                    + " at server tick %d), its mob id 3 ticks later %d (first mob client #%d); second mob summoned at %d;"
                    + " attacks on the first mob %d, on the second %d", endA, endB, remBAtA, tickA, bMobAt3, idA, tickB, onA, onB));
            c.check(endA != null && endB != null && Math.abs(endB.x - endA.x) > 0.4 && Math.abs(endB.x - endA.x) < 1.1,
                    "the two landing spots were not about 0.75 blocks apart - nothing was tested");
            c.check(doneA && doneB && idA >= 0, "a mob never appeared - nothing was tested");
            c.check(remBAtA > 1.5, "the second trip had only " + remBAtA + " ticks left when the first mob appeared - the"
                    + " timers did not overlap, nothing was tested");
            c.check(bMobAt3 != idA, "the second trip (time left) took the first trip's mob #" + idA + " as its own");
            c.check(onA >= 1, "the first mob was never attacked");
            c.check(onB >= 1, "the second mob was never attacked");
        } finally {
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    /**
     * Owner's last mob, 2026-11-03: the Watcher stood near the line to the mob and the Trigger Bot held the click for 10
     * ticks. The Watcher is only a blocker when a shot would really meet him: a projectile's margin (0.3 past his box),
     * not the 0.6 kept for every other thing in the room. A decoy stands in for the Watcher (the test one is a stand, which
     * never blocks anything), set as the Watcher id; the line runs along -x to a target 8 blocks away.
     */
    private static void watcherLine(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("cheat only: the line-of-fire check is not in the legit jar");
            return;
        }
        Object realWatcher = c.onClient(mc -> Mod.field(Mod.ROOT + BC, "watcherEntityId"));
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            realWatcher = c.onClient(mc -> Mod.field(Mod.ROOT + BC, "watcherEntityId"));
            standAt(c, PX, PZ, 90f, 0f);
            decoy(c, "lofTarget", PX - 8.0, PZ);
            boolean[] clear = new boolean[3];
            double[] offs = {0.0, 0.15, 0.45}; // distance of the Watcher's box edge from the line (0.0: centered on it)
            for (int k = 0; k < 3; k++) {
                c.server().command("kill @e[tag=bcdecoy,name=lofWatcher]");
                c.ctx().waitTicks(2);
                decoy(c, "lofWatcher", PX - 4.0, PZ + (k == 0 ? 0.0 : 0.3 + offs[k]));
                final int kk = k;
                clear[k] = c.onClient(mc -> {
                    int w = clientId(mc, "lofWatcher");
                    int t = clientId(mc, "lofTarget");
                    if (w < 0 || t < 0) {
                        return null;
                    }
                    Mod.setField(BC, "watcherEntityId", w);
                    net.minecraft.world.entity.Entity target = mc.level.getEntity(t);
                    float[] l = look(mc, target.getBoundingBox().getCenter());
                    mc.player.setYRot(l[0]);
                    mc.player.setXRot(l[1]);
                    return (Boolean) Mod.staticCall(BC, "lineOfFireClear", mc, target);
                }) == Boolean.TRUE;
            }
            c.note("Watcher on the line: centered clear=" + clear[0] + ", edge 0.15 off clear=" + clear[1] + ", edge 0.45 off"
                    + " clear=" + clear[2]);
            // Owner 2026-11-03: the Watcher is not an obstacle (his beam goes through it): never held, even centered.
            c.check(clear[0], "the Watcher standing on the line held the shot");
            c.check(clear[1], "the Watcher 0.15 blocks from the line held the shot");
            c.check(clear[2], "the Watcher 0.45 blocks past the line held the shot");
        } finally {
            final Object back = realWatcher;
            c.onClient(mc -> {
                Mod.setField(BC, "watcherEntityId", back);
                return null;
            });
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    /** A plain husk that is NOT a blood mob, named {@code name}, standing still at (x, 151, z). */
    private static void decoy(Session c, String name, double x, double z) {
        c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,"
                + "Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"%s\"}", x, z, name));
        c.ctx().waitTicks(3);
    }

    private static void clearDecoys(Session c) {
        c.server().command("kill @e[tag=bcdecoy]");
        c.server().command("kill @e[tag=bcstar]");
        c.ctx().waitTicks(3);
    }

    /** The client entity id of the living husk named {@code name}, or -1. */
    private static int clientId(Minecraft mc, String name) {
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e.isAlive() && e.getCustomName() != null && e.getCustomName().getString().equals(name)) {
                return e.getId();
            }
        }
        return -1;
    }

    private static long namedAttacks(Session c, long since, String name) {
        return c.hx().events(since, "attack_entity").stream()
                .filter(e -> e.has("name") && e.get("name").getAsString().equals(name)).count();
    }

    // ---- 190 --------------------------------------------------------------------------------------------------------

    private static void bloodEsp(Session c) {
        try (HxKit.Settings s = base(c)) {
            // Blood Camp itself OFF: Dungeon ESP's Blood Mobs tracks the Watcher's mobs on its own.
            boolean[] was = c.onClient(mc -> new boolean[]{(Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"),
                    (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getStarredMobsRaw"),
                    (Boolean) Mod.call(Mod.cfg(ESP_CFG), "isRoomScoped")});
            s.with(BC_CFG, "Enabled", false)
                    .custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was[0]))
                    .custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", true),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", was[1]))
                    .custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setRoomScoped", false),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setRoomScoped", was[2]));
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            int starColor = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getStarredColor"));
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            // A random mob, and a starred mob (a zombie with its "star ... heart" stand), both in plain view.
            decoy(c, "decoy", -417.5, -417.5);
            c.server().command("summon zombie -422.5 151 -421.5 {Tags:[\"bcstar\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"starz\"}");
            c.server().command("summon armor_stand -422.5 152 -421.5 {Tags:[\"bcstar\"],Invisible:1b,NoGravity:1b,"
                    + "CustomNameVisible:1b,CustomName:\"✯ Zombie 100❤\"}");
            Object[][] seen = new Object[2][];
            nextServerStep = i -> {
                if (i == 95) {
                    // Out of the Blood Room (room tile x -8): it must stay highlighted.
                    c.server().command("tp @e[tag=bc1015] -440.5 151 -417.5");
                }
            };
            Trip t = trip(c, Mob.HURTABLE, false, 30, (i, mc) -> {
                if (i == 90 || i == 105) {
                    @SuppressWarnings("unchecked")
                    Map<Integer, Integer> drawn = (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
                    int blood = clientId(mc, "blood");
                    net.minecraft.world.entity.Entity be = blood < 0 ? null : mc.level.getEntity(blood);
                    seen[i == 90 ? 0 : 1] = new Object[]{drawn.get(blood), drawn.get(clientId(mc, "decoy")),
                            drawn.get(clientId(mc, "starz")), be == null ? Double.NaN : be.getX()};
                }
            });
            c.note("blood mob ESP: in the room " + java.util.Arrays.toString(seen[0]) + " (blood, decoy, starred, x);"
                    + " moved out " + java.util.Arrays.toString(seen[1]) + "; red is " + Integer.toHexString(red)
                    + ", starred " + Integer.toHexString(starColor));
            c.check(t.tracked, "the trip was never tracked");
            c.check(seen[0] != null && Integer.valueOf(red).equals(seen[0][0]), "the blood mob was not drawn red");
            c.check(seen[0] != null && seen[0][1] == null, "a mob that is not a blood mob was highlighted");
            c.check(seen[0] != null && !Integer.valueOf(red).equals(seen[0][2]), "the starred mob was drawn as a blood mob");
            c.check(seen[1] != null && (Double) seen[1][3] < -425.0, "the blood mob was not moved out of the room");
            c.check(seen[1] != null && Integer.valueOf(red).equals(seen[1][0]),
                    "the blood mob stopped being highlighted once it left the Blood Room");
        } finally {
            nextServerStep = null;
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    // ---- 191 --------------------------------------------------------------------------------------------------------

    private static void onlyBloodMobs(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, 0f, 0f);
            // A plain mob right in front of him, in reach, in the room - closer than any blood mob.
            decoy(c, "decoy", -418.5, -418.0);
            long since = c.hx().head();
            c.ctx().waitTicks(40);
            Object point = c.onClient(mc -> Mod.staticCall(BC, "lastAuraPoint"));
            long early = namedAttacks(c, since, "decoy");
            c.note("a plain mob alone in front of him: " + early + " attack(s) on it, aura point " + point);
            Trip t = trip(c, Mob.HURTABLE, false, 30, null);
            long onDecoy = namedAttacks(c, since, "decoy");
            long onBlood = namedAttacks(c, since, "blood");
            c.note("with a blood mob landing too: " + onDecoy + " attack(s) on the plain mob, " + onBlood
                    + " on the blood mob; " + fmt(t));
            c.check(onDecoy == 0 && point == null, "the Aura went for a mob that is not a blood mob");
            if (cheat) {
                c.check(onBlood >= 1, "control: the Aura never attacked the blood mob");
            }
        } finally {
            clearDecoys(c);
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    // ---- 192 --------------------------------------------------------------------------------------------------------

    private static void lineOfFire(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, MAGE);
            // A plain mob standing on the line from his eye to the landing spot: no click may go.
            stand(c, 0f, 0f);
            decoy(c, "decoy", -420.0, -418.5);
            int blocks0 = cheat ? intStat(c, "lineOfFireBlocks") : 0;
            int a0 = cheat ? intStat(c, "auraAttacks") : 0;
            long since = c.hx().head();
            Trip blocked = trip(c, Mob.HURTABLE, false, 30, null);
            int blocks = (cheat ? intStat(c, "lineOfFireBlocks") : 0) - blocks0;
            int auraClicks = (cheat ? intStat(c, "auraAttacks") : 0) - a0;
            long onDecoy = namedAttacks(c, since, "decoy");
            c.note("plain mob in the line of fire: aura clicks " + auraClicks + ", line-of-fire holds " + blocks
                    + ", attacks on the plain mob " + onDecoy + ", " + fmt(blocked));
            clearDecoys(c);
            // Control: nothing in the way.
            stand(c, 0f, 0f);
            int a1 = cheat ? intStat(c, "auraAttacks") : 0;
            Trip open = trip(c, Mob.HURTABLE, false, 30, null);
            int openClicks = (cheat ? intStat(c, "auraAttacks") : 0) - a1;
            c.note("nothing in the way: aura clicks " + openClicks + ", " + fmt(open));
            if (!cheat) {
                c.check(auraClicks + openClicks == 0, "legit jar: the Aura clicked");
                return;
            }
            c.check(auraClicks == 0 && blocked.serverAttacks.isEmpty() && onDecoy == 0,
                    "a click went with a plain mob in the line of fire");
            c.check(blocks >= 1, "the line-of-fire check never held a click - nothing was tested");
            c.check(openClicks >= 1, "control: with nothing in the way the Aura never clicked");
        } finally {
            clearDecoys(c);
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    // ---- 193 (bloodcamp-5-1015) ---------------------------------------------------------------------------------------

    /** A husk named {@code mobName} with a Hypixel-style name-tag stand reading {@code tag} just above it - no trip. */
    private static void taggedHusk(Session c, String mobName, String tag, double x, double z) {
        c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,"
                + "Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"%s\"}", x, z, mobName));
        c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],Invisible:1b,"
                + "NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"%s\"}", x, z, tag));
        c.ctx().waitTicks(3);
    }

    private static void namedBloodMobs(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            boolean[] was = c.onClient(mc -> new boolean[]{(Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw")});
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was[0]));
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, AWAY_YAW, 10f);
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            long since = c.hx().head();
            // A Revoker already standing in the room - Blood Camp never saw it land - and a look-alike whose tag is not
            // a Hypixel mob tag (a chat-style line), both in reach.
            taggedHusk(c, "namedblood", "Revoker 1.4M❤", -421.0, -417.5);
            taggedHusk(c, "lookalike", "[VIP] Revoker: hi ❤", -417.5, -421.0);
            Object[] seen = new Object[2];
            for (int i = 0; i < 80; i++) {
                c.ctx().waitTicks(1);
                if (i == 20) {
                    Object[] r = c.onClient(mc -> {
                        @SuppressWarnings("unchecked")
                        Map<Integer, Integer> drawn = (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
                        return new Object[]{drawn.get(clientId(mc, "namedblood")), drawn.get(clientId(mc, "lookalike"))};
                    });
                    seen = r;
                }
            }
            long onNamed = namedAttacks(c, since, "namedblood");
            long onLookalike = namedAttacks(c, since, "lookalike");
            c.note("named Revoker (never seen landing): ESP color " + seen[0] + ", attacks " + onNamed + "; look-alike tag:"
                    + " ESP color " + seen[1] + ", attacks " + onLookalike + "; red " + Integer.toHexString(red));
            c.check(Integer.valueOf(red).equals(seen[0]), "the named blood mob was not highlighted red");
            c.check(seen[1] == null, "a mob whose tag only looks like a blood mob's was highlighted");
            c.check(onLookalike == 0, "the Aura attacked a mob whose tag only looks like a blood mob's");
            if (cheat) {
                c.check(onNamed >= 1, "the Aura never attacked the named blood mob");
            } else {
                c.check(onNamed == 0, "legit jar: something attacked");
            }
        } finally {
            clearDecoys(c);
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    /**
     * bloodhl-1130 (his 2026-11-30 camp: a Livid was not highlighted and mobs outside the room were). A "Healthy Livid"
     * in the Blood Room is tagged, then leaves the client's range and walks back in beyond the room's tile: it stays a
     * highlighted blood mob. A husk of another room that only happens to be the entity just before a blood name tag (ids run
     * in order across the floor) is never one.
     */
    private static void lividOutside(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was));
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            taggedHusk(c, "bhlivid", "Healthy Livid 16.9M❤", -421.0, -417.5);
            // A husk of another room tile, then a blood tag in the room: the tag's id is the husk's + 1.
            c.server().command("summon husk -440.5 151 -417.5 {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"bhfar\"}");
            c.server().command("summon armor_stand -418.5 152.2 -415.5 {Tags:[\"bcdecoy\"],Invisible:1b,NoGravity:1b,"
                    + "Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}");
            c.ctx().waitTicks(30);
            Object[] in = c.onClient(mc -> {
                int id = clientId(mc, "bhlivid");
                return new Object[]{id >= 0 && bloodIds(mc).contains(id), drawn(mc).get(id)};
            });
            // Out of the client's range, then back, one room tile over.
            c.server().command("tp @e[type=husk,name=bhlivid,limit=1] -421.0 151 -317.5");
            c.ctx().waitTicks(40);
            c.server().command("tp @e[type=husk,name=bhlivid,limit=1] -440.5 151 -417.5");
            c.ctx().waitTicks(40);
            Object[] out = c.onClient(mc -> {
                int id = clientId(mc, "bhlivid");
                int far = clientId(mc, "bhfar");
                return new Object[]{id >= 0 && bloodIds(mc).contains(id), drawn(mc).get(id),
                        far >= 0 && bloodIds(mc).contains(far), drawn(mc).get(far)};
            });
            c.note(String.format(Locale.ROOT, "Livid in room %s/%s, after leaving and walking out of the tile %s/%s; "
                    + "other-room husk before a tag %s/%s; red %s", in[0], in[1], out[0], out[1], out[2], out[3],
                    Integer.toHexString(red)));
            c.check(Boolean.TRUE.equals(in[0]) && Integer.valueOf(red).equals(in[1]),
                    "control: the Healthy Livid in the Blood Room was not a highlighted blood mob");
            c.check(Boolean.TRUE.equals(out[0]) && Integer.valueOf(red).equals(out[1]),
                    "the Livid that walked out of the room was dropped or no longer highlighted");
            c.check(Boolean.FALSE.equals(out[2]) && out[3] == null,
                    "a mob of another room became a blood mob because a blood tag stood in the room");
        } finally {
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    // ---- 1101 (doc-blood-1101: the to-do Doc's BLOOD CAMP STUFF and STARRED MOB HIGHLIGHT) ---------------------------

    private static final String BC_MT = "bloodcamp.BloodCampMoveTimer";
    private static final String BC_STATS = "bloodcamp.BloodCampStats";

    @SuppressWarnings("unchecked")
    private static java.util.Set<Integer> bloodIds(Minecraft mc) {
        return (java.util.Set<Integer>) Mod.staticCall(BC, "bloodMobIds");
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> drawn(Minecraft mc) {
        return (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
    }

    /** An entity of {@code type} named {@code mobName} with a name-tag stand reading {@code tag} summoned right after it. */
    private static void taggedMob(Session c, String type, String mobName, String tag, double x, double z) {
        c.server().command(String.format(Locale.ROOT, "summon %s %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,"
                + "Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"%s\"}", type, x, z, mobName));
        c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],Invisible:1b,"
                + "NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"%s\"}", x, z, tag));
        c.ctx().waitTicks(3);
    }

    /**
     * killer560, 2026-11-01: "Sometimes it is highlighting those silverfish for the esp", "it can highlight the watcher",
     * and "something is highlighting all fels ... It is coming currently from the blood mob highlight". A blood name tag
     * over a silverfish (his 2026-10-29 log: "blood mob tagged by name tag: silverfish"), a blood name tag over a zombie
     * wearing the Watcher's skull, and a "Fels" tag one room tile away must not make a blood mob; a Revoker and a Fels
     * inside the Blood Room still must (control).
     */
    private static void exclusions(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was));
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            String wtex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "WATCHER_SKULL_TEXTURES")));
            taggedHusk(c, "xrevoker", "Revoker 1.4M❤", -421.0, -417.5);
            taggedMob(c, "silverfish", "xsilver", "Mute 5❤", -417.5, -421.0);
            taggedHusk(c, "xfelsin", "Fels 1.2M❤", -418.5, -415.5);
            taggedHusk(c, "xfelsout", "Fels 1.2M❤", -440.5, -417.5);
            c.server().command(String.format(Locale.ROOT, "summon zombie -416.5 151 -416.5 {Tags:[\"bcdecoy\"],NoAI:1b,"
                    + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"xwatcher\","
                    + "equipment:{head:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:profile\":{properties:"
                    + "[{name:\"textures\",value:\"%s\"}]}}}}}", wtex));
            c.server().command("summon armor_stand -416.5 152.2 -416.5 {Tags:[\"bcdecoy\"],Invisible:1b,NoGravity:1b,"
                    + "Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}");
            c.ctx().waitTicks(30);
            Object[] r = c.onClient(mc -> {
                java.util.Set<Integer> ids = bloodIds(mc);
                Map<Integer, Integer> d = drawn(mc);
                int w = clientId(mc, "xwatcher");
                net.minecraft.world.entity.Entity we = w < 0 ? null : mc.level.getEntity(w);
                boolean skinned = we instanceof net.minecraft.world.entity.LivingEntity le
                        && le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                        .is(net.minecraft.world.item.Items.PLAYER_HEAD);
                String[] names = {"xrevoker", "xsilver", "xfelsin", "xfelsout", "xwatcher"};
                Object[] out = new Object[names.length * 2 + 1];
                for (int i = 0; i < names.length; i++) {
                    int id = clientId(mc, names[i]);
                    out[i * 2] = id >= 0 && ids.contains(id);
                    out[i * 2 + 1] = d.get(id);
                }
                out[names.length * 2] = skinned;
                return out;
            });
            c.note(String.format(Locale.ROOT, "blood mob / ESP color: revoker %s/%s, silverfish %s/%s, Fels in room %s/%s,"
                    + " Fels one tile over %s/%s, Watcher-skull zombie %s/%s (skull on it client-side: %s); red %s",
                    r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], Integer.toHexString(red)));
            c.check(Boolean.TRUE.equals(r[0]) && Integer.valueOf(red).equals(r[1]),
                    "control: the Revoker in the Blood Room was not a highlighted blood mob");
            c.check(Boolean.TRUE.equals(r[4]), "control: a Fels inside the Blood Room was not a blood mob");
            c.check(Boolean.FALSE.equals(r[2]) && r[3] == null, "the silverfish under a blood name tag was a blood mob");
            c.check(Boolean.FALSE.equals(r[6]) && r[7] == null, "a Fels one room tile from the Watcher was a blood mob");
            if (Boolean.TRUE.equals(r[10])) {
                c.check(Boolean.FALSE.equals(r[8]) && r[9] == null, "the zombie in the Watcher's skull was a blood mob");
            } else {
                c.note("the Watcher-skull zombie's head did not reach the client - that check was not made");
            }
        } finally {
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-01: "I had a primal fear spawn in the room as blood camp was happening and trigger bot would hit
     * it as well. And the mob esp would highlight it." A husk named "Primal Fear" lands where a trip ends, under his aim:
     * it must not become a blood mob, be highlighted or be attacked. Control: the same trip with a plain blood husk is.
     */
    private static void primalFearTrip(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was));
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, 0f, 0f);
            long since = c.hx().head();
            Object[] seen = new Object[2];
            nextHuskName = "Primal Fear";
            Trip fear = trip(c, Mob.HURTABLE, true, 20, (i, mc) -> {
                int id = clientId(mc, "Primal Fear");
                if (id >= 0) {
                    seen[0] = Boolean.TRUE.equals(seen[0]) || bloodIds(mc).contains(id);
                    seen[1] = seen[1] != null ? seen[1] : drawn(mc).get(id);
                }
            });
            long onFear = namedAttacks(c, since, "Primal Fear");
            c.note("Primal Fear on the landing spot: blood mob " + seen[0] + ", ESP color " + seen[1] + ", attacks on it "
                    + onFear + "; " + fmt(fear));
            c.check(fear.tracked, "the trip was never tracked - nothing was tested");
            c.check(!Boolean.TRUE.equals(seen[0]) && seen[1] == null, "the Primal Fear was taken for a blood mob");
            c.check(onFear == 0 && fear.serverAttacks.isEmpty(), "the Primal Fear was attacked");
            stand(c, 0f, 0f);
            Trip control = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("control, a blood husk on the spot: " + fmt(control));
            if (cheat) {
                c.check(control.attacks >= 1 && !control.serverAttacks.isEmpty(), "control: the blood husk was not attacked");
            } else {
                c.check(control.serverAttacks.isEmpty(), "legit jar: something attacked");
            }
        } finally {
            nextHuskName = null;
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-01: "for aura sometimes it is a bit too snappy ... Dont have it track until the timer is about to
     * go off ... it was doing kind of this snap thing if a mob was spawned with a new one being spawned close to it."
     * Facing 70 degrees away, the Aura must pick the mob only a reaction plus its turn before the click moment (never the
     * old 35 ticks before due), still be on it to attack it, and never jump while resting on a point that moved (the
     * husk appearing 2 ticks after the mob is due moves the point from the empty spot to the husk's chest).
     */
    private static void auraLatePick(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            stand(c, AWAY_YAW, 10f);
            int[] firstTurnTick = {-1};
            nextSummonDelay = 2;
            Trip t = trip(c, Mob.HURTABLE, false, 30, (i, mc) -> {
                if (firstTurnTick[0] < 0 && Mod.staticCall(BC, "lastAuraPoint") != null) {
                    firstTurnTick[0] = i;
                }
            });
            if (!cheat) {
                c.check(t.serverAttacks.isEmpty() && firstTurnTick[0] < 0, "legit jar: the Aura turned or attacked");
                return;
            }
            double pickedAt = c.onClient(mc -> (Double) Mod.staticCall(BC, "auraPickedAtRemaining"));
            float rest = c.onClient(mc -> (Float) Mod.staticCall(BC, "auraMaxRestingFrameYaw"));
            float tickYaw = c.onClient(mc -> (Float) Mod.staticCall(BC, "auraMaxTickYaw"));
            c.note(String.format(Locale.ROOT, "aura picked the mob at loop tick %d of %.1f to due, %.1f ticks before its click"
                    + " moment; biggest resting frame turn %.2f deg, biggest tick turn %.2f; %s", firstTurnTick[0], t.due,
                    pickedAt, rest, tickYaw, fmt(t)));
            c.check(firstTurnTick[0] >= 0, "the Aura never picked the mob - nothing was tested");
            // bloodaura-rotate-1118 (killer560, 2026-11-18: "the second that a new mob spawn spot is posted ... it should start aiming
            // there"): Rotate mode pre-aims, so the pick is now early (the old late-pick rule is retired); the click moment, the
            // attack and the no-jump rules below still hold, and 1118-bloodaura-preaim tests the early turn itself.
            c.check(!Double.isNaN(pickedAt) && pickedAt > 24.0, "the Aura picked the mob only " + pickedAt
                    + " ticks before its click moment; Rotate pre-aims from the moment the spot is posted");
            c.check(!t.serverAttacks.isEmpty(), "the Aura never attacked the mob");
            c.check(rest <= 4.0f, "while resting on the mob the Aura jumped " + rest + " degrees in one frame");
            c.check(tickYaw <= 26.0f + 1e-3f, "a tick's turn was " + tickYaw + " degrees, over the 26 cap");
        } finally {
            nextSummonDelay = null;
            holding(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    private static final String CLASS_ENUM = "dungeonclass.DungeonClass";

    private static void pick(Session c, String ign, String cls) {
        c.onClient(mc -> Mod.staticCall("dungeonclass.ClassOverrides", cls == null ? "clear" : "set", cls == null
                ? new Object[]{ign} : new Object[]{ign, Mod.enumValue(CLASS_ENUM, cls)}));
    }

    private static String selfClassName(Session c) {
        return String.valueOf(c.<Object>onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "selfClass")));
    }

    private static void showClass(Session c, String me, String cls, String want) {
        HxKit.tab(c, "template", "dungeon", "players", List.of(HxKit.player("HxMateA", "Mage", "[MVP+]"), HxKit.player(me, cls, null)));
        c.waitUntil("detected class " + want, mc -> want.equals(String.valueOf(Mod.staticCall("leapmenu.PartyTracker",
                "detectedClassOf", me))), 60);
    }

    /** 1119: a Leap Order pick on his own name (ARCHER) must not beat the class the game shows (MAGE): selfClass and the
     *  leap menu follow the game, the stale pick is dropped, Mage Only acts; a pick still counts before any class is
     *  detected; and the reverse (shown ARCHER, pick MAGE) holds with Mage Only on. */
    private static void mageOnlySwap(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        String me = HxKit.self(c);
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "MageOnly", true);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            // (a) nothing detected yet: the pick is the class.
            pick(c, me, "MAGE");
            c.check("MAGE".equals(selfClassName(c)), "no class detected, pick MAGE: selfClass was " + selfClassName(c));
            Trip early = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("pick MAGE, nothing detected: " + fmt(early));
            c.check(early.tracked && early.clicks >= 1 && !early.serverAttacks.isEmpty(), "pick MAGE before detection: no click went out");
            // (b) game shows MAGE, stale pick ARCHER.
            pick(c, me, "ARCHER");
            showClass(c, me, "Mage", "MAGE");
            c.check("MAGE".equals(selfClassName(c)), "pick ARCHER, game shows MAGE: selfClass was " + selfClassName(c));
            c.check("MAGE".equals(String.valueOf(c.<Object>onClient(mc -> Mod.staticCall("leapmenu.LeapMenuFeature", "playingClass")))),
                    "the leap menu does not play MAGE");
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("dungeonclass.ClassOverrides", "has", me)),
                    "the stale ARCHER pick is still saved on his name");
            stand(c, 0f, 0f);
            Trip mage = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("game MAGE, pick ARCHER: " + fmt(mage));
            c.check(mage.tracked && mage.clicks >= 1 && !mage.serverAttacks.isEmpty(), "game MAGE: Mage Only held the Trigger Bot");
            // (c) game shows ARCHER: holds.
            showClass(c, me, "Archer", "ARCHER");
            pick(c, me, null);
            stand(c, 0f, 0f);
            Trip arch = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("game ARCHER: " + fmt(arch));
            c.check(arch.tracked && arch.clicks == 0 && arch.serverAttacks.isEmpty(), "game ARCHER: Mage Only clicked");
        } finally {
            pick(c, me, null);
            c.hx().removeStands();
        }
    }

    /** killer560, 2026-11-01: "Have an option to only toggle as mage." With Mage Only on and no class (not the Mage), the
     *  Trigger Bot must not click a trip he aims at; with it off it must (control). */
    private static void mageOnly(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "MageOnly", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            Trip held = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("Mage Only, not the Mage: " + fmt(held));
            c.check(held.tracked, "the trip was never tracked - nothing was tested");
            c.check(held.clicks == 0 && held.serverAttacks.isEmpty(), "with Mage Only on and not the Mage it clicked");
            if (cheat) {
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(BC_CFG), "setMageOnly", false);
                    return null;
                });
                stand(c, 0f, 0f);
                Trip open = trip(c, Mob.HURTABLE, true, 20, null);
                c.note("Mage Only off: " + fmt(open));
                c.check(open.clicks >= 1 && !open.serverAttacks.isEmpty(), "control: with Mage Only off it never clicked");
            }
        } finally {
            c.hx().removeStands();
        }
    }

    /** A flying skull stand sent a second time under its id mid-trip (Hypixel does it after a warp in): its box stays and the kill is on time. */
    private static void resentStand(Session c) {
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            if (Mod.isCheat()) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            stand(c, 0f, 0f);
            int[] seen = {0, 0};
            Trip t = trip(c, Mob.HURTABLE, true, 20, (i, mc) -> {
                if (i == 10) {
                    for (Object stand : new ArrayList<>(((Map<?, ?>) Mod.field(Mod.ROOT + BC, "bloodMobs")).keySet())) {
                        dev.testkit.gametest.Resent.twice(mc, (net.minecraft.world.entity.Entity) stand);
                        seen[0]++;
                    }
                } else if (i == 14) {
                    for (Object stand : ((Map<?, ?>) Mod.field(Mod.ROOT + BC, "bloodMobs")).keySet()) {
                        seen[1] += ((net.minecraft.world.entity.Entity) stand).isRemoved() ? 1 : 0;
                    }
                }
            });
            c.note("sent again mid-trip: " + seen[0] + ", old copies still followed 4 ticks later: " + seen[1] + "; " + fmt(t));
            c.check(t.tracked && seen[0] == 1, "premise: one tracked stand sent again, got " + seen[0]);
            c.check(seen[1] == 0, "the old copy of the stand is still the one followed");
            c.check(!Double.isNaN(t.killAt), "the kill timer never went off for the stand sent twice");
            if (Mod.isCheat()) {
                c.check(t.attacks >= 1, "the Trigger Bot never hit the mob whose stand was sent twice");
            }
        } finally {
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-01: "Sometimes if it lags then it wont pick up a mob spawning arrow thing either." A trip whose first
     * movement arrives as an absolute teleport packet (a 9-block step: what a server sends after a stall instead of relative
     * moves) must be tracked like one made of move packets: a path, and its landing spot one wave's length along +x.
     */
    private static void teleportStep(Session c) {
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            int abs0 = intStat(c, "absoluteMoves");
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall(BC_MT, "isFirstSpawns"));
            double scale = firstWave ? 16.1 : 11.9;
            double x0 = -420.5 - scale - 1.0;
            // 4 blocks back: the stand must stay within Blood Camp's 20 blocks of the Watcher before the step (a 9-block
            // step started 22 blocks out and was rightly ignored, first run).
            nextTeleportStep = 4.0;
            // The landing spot a few ticks into the trip: the server stand is moved with the teleport, and its tracker's own
            // next packet (relative to where IT last was) briefly pulls the client's copy back, which can show for a tick.
            Vec3[] settled = new Vec3[1];
            Trip t = trip(c, Mob.NONE, false, 5, (i, mc) -> {
                if (i == 10) {
                    settled[0] = endVector();
                }
            });
            if (settled[0] != null) {
                t = new Trip(t.tracked(), settled[0], t.killAt(), t.triggerAt(), t.clicks(), t.attacks(), t.retries(),
                        t.serverAttacks(), t.firstTick(), t.due(), t.looks(), t.auraPoint(), t.everTurning(), t.inRoom());
            }
            int abs = intStat(c, "absoluteMoves") - abs0;
            c.note(String.format(Locale.ROOT, "teleport first step: absolute moves taken %d, tracked %s, landing %s (stand"
                    + " started at x %.2f, want about x %.2f)", abs, t.tracked, t.end, x0, x0 + scale));
            c.check(abs >= 1, "the teleport packet was never taken as a trip step");
            c.check(t.tracked && t.end != null, "the trip that began with a teleport was never tracked");
            c.check(t.end != null && Math.abs(t.end.x - (x0 + scale)) < 1.6 && Math.abs(t.end.z - (-417.5)) < 0.6,
                    "the landing spot " + t.end + " is not " + scale + " along +x from the stand");
        } finally {
            nextTeleportStep = null;
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-01: mob ticks alive "from the second kill goes off to the second the first mob is killed ... Then
     * from there on out it should only count every tick a blood mob is alive", with a HUD line and an end-of-run party
     * message. The Watcher's lines arrive as chat; the kill timer is brought to 10 ticks away; two tagged blood husks are
     * killed 20 and 35 ticks after it. The count must be ~20 at the first kill, ~35 at the second and then stop.
     */
    /** partymsg-1108: the camp clears before the kill timer was read (phase WAITING_KILL: the Watcher's move not seen). The
     *  old code returned without a word and the party never got its line; the /pc must reach the server. */
    private static void partyWire(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "PartyMessage", true).with(BC_CFG, "PartyMessageAnyClass", true).with(BC_CFG, "PartyMessageLag", false);
            c.hx().stub(null, "pc");
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
            c.ctx().waitTicks(5);
            String phase0 = c.onClient(mc -> (String) Mod.staticCall(BC_STATS, "phaseName"));
            c.check("WAITING_KILL".equals(phase0), "setup: phase " + phase0 + ", want WAITING_KILL");
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            String pc = HxKit.awaitCommand(c, "pc Blood Camp", 60);
            c.ctx().waitTicks(20);
            List<String> sent = HxKit.commandsStarting(c, "pc Blood Camp");
            c.check(sent.size() == 1, "the party line went " + sent.size() + " times: " + sent);
            c.note("clear before the kill timer sent /" + pc);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /** bloodcamp-nonmage-1123: he played Archer and only leaped into the Mage's camp (his 11-23 17:00 run sent "Blood Camp: 261
     *  ticks lost" as his own). In the room after the kill timer with a known non-Mage class he did not camp: no party line
     *  unless Send For Any Class is on (then one); a Mage in the same spot camped. Tab: a Mage mate, or nobody else. */
    private static void nonMageStats(Session c) {
        String me = HxKit.self(c);
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "PartyMessage", true).with(BC_CFG, "PartyMessageLag", false);
            c.hx().stub(null, "pc");
            // class, Mage mate in the tab, Send For Any Class -> camped, messages sent
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 0, false, 0);
            nonMageCamp(c, me, "Archer", "ARCHER", false, false, 0, false, 0);
            nonMageCamp(c, me, "Archer", "ARCHER", true, true, 0, false, 1);
            nonMageCamp(c, me, "Mage", "MAGE", false, false, 0, true, 1);
            // owner 11-23: an Archer who really kills the blood mobs camps (3 or more of his own kills), one who killed one or two does not
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 4, true, 1);
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 2, false, 0);
            // the real path (no test seam): three blood mobs killed with his look on each and his left button held / an item use
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 3, true, 1, "attack");
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 3, true, 1, "use");
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 3, false, 0, "none");
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 3, false, 0, "away");
            nonMageCamp(c, me, "Archer", "ARCHER", true, false, 2, false, 0, "attack");
        } finally {
            c.ctx().runOnClient(mc -> mc.options.keyAttack.setDown(false));
            c.hx().removeStands();
            clearDecoys(c);
            // his class must not leak into the next case (1101-bloodcamp-stats reads an unknown class as a Mage)
            HxKit.tab(c, "template", "area", "area", "Hub");
            c.waitUntil("no class left", mc -> Mod.staticCall("leapmenu.PartyTracker", "selfClass") == null, 100);
        }
    }

    private static void nonMageCamp(Session c, String me, String cls, String want, boolean mageMate, boolean anyClass,
                                    int ownKills, boolean wantCamped, int wantSent) {
        nonMageCamp(c, me, cls, want, mageMate, anyClass, ownKills, wantCamped, wantSent, null);
    }

    /** {@code how}: null = the test seam; "attack" = left button held and a look on each mob; "use" = an item use before each
     *  kill; "none" = look on each mob, no click; "away" = button held but the look elsewhere. All kill real tagged husks. */
    private static void nonMageCamp(Session c, String me, String cls, String want, boolean mageMate, boolean anyClass,
                                    int ownKills, boolean wantCamped, int wantSent, String how) {
        String tag = cls + (mageMate ? " with a Mage mate" : " alone") + (anyClass ? ", any class" : "") + ", own kills " + ownKills
                + (how == null ? "" : " (" + how + ")");
        c.onClient(mc -> {
            Mod.staticCall(BC_MT, "reset");
            Mod.call(Mod.cfg(BC_CFG), "setPartyMessageAnyClass", anyClass);
            return null;
        });
        HxKit.tab(c, "template", "dungeon", "players", mageMate ? List.of(HxKit.player("HxMateA", "Mage", "[MVP+]"), HxKit.player(me, cls, null))
                : List.of(HxKit.player(me, cls, null)));
        c.waitUntil("detected class " + want, mc -> want.equals(String.valueOf(Mod.staticCall("leapmenu.PartyTracker",
                "detectedClassOf", me))), 60);
        watcher(c, WATCHER_IN);
        stand(c, 0f, 0f);
        if (how != null) {
            for (int k = 0; k < 3; k++) {
                taggedHusk(c, "own" + k, "Revoker 1M❤", PX + REAL_DX[k], PZ + REAL_DZ[k]);
            }
        }
        c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
        c.ctx().waitTicks(5);
        c.hx().chat("[BOSS] The Watcher: Let's see how you can handle this.");
        c.ctx().waitTicks(5);
        int sent0 = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "partyMessagesSent"));
        c.onClient(mc -> {
            long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
            int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
            Mod.setField(BC_MT, "moveAtElapsed", elapsed + 10 + lead);
            return null;
        });
        c.waitUntil("the kill timer goes off (" + tag + ")", mc -> "WAITING_SPAWN".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
        c.onClient(mc -> Mod.staticCall(BC_STATS, "tripMobLandedForTest", -1));
        for (int k = 0; k < ownKills; k++) {
            if (how == null) {
                int id = 910000 + k;
                c.onClient(mc -> Mod.staticCall(BC_STATS, "ownKillForTest", id));
            } else {
                realKill(c, how, k);
            }
        }
        c.ctx().runOnClient(mc -> mc.options.keyAttack.setDown(false));
        c.ctx().waitTicks(20);
        c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
        c.ctx().waitTicks(5);
        boolean camped = c.onClient(mc -> (Boolean) Mod.staticCall(BC_STATS, "camped"));
        int sent = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "partyMessagesSent")) - sent0;
        c.note(tag + ": camped " + camped + ", party lines " + sent);
        c.check(camped == wantCamped, tag + ": camped read " + camped + ", want " + wantCamped);
        c.check(sent == wantSent, tag + ": party lines sent " + sent + ", want " + wantSent);
        c.hx().removeStands();
        if (how != null) {
            clearDecoys(c);
        }
    }

    /** Mob offsets from his spot (south, east, west), 4 blocks out. */
    private static final double[] REAL_DX = {0, 4, -4};
    private static final double[] REAL_DZ = {4, 0, 0};
    private static final float[] REAL_YAW = {0f, -90f, 90f};

    /** Kill tagged husk {@code own<k>} the way a player does: look at it (or away), click, and the server kills it. */
    private static void realKill(Session c, String how, int k) {
        float yaw = "away".equals(how) ? REAL_YAW[k] + 180f : REAL_YAW[k];
        c.onClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(9f);
            return null;
        });
        c.ctx().waitTicks(3);
        boolean hold = "attack".equals(how) || "away".equals(how);
        if (hold) {
            c.ctx().runOnClient(mc -> mc.options.keyAttack.setDown(true));
        }
        if ("use".equals(how)) {
            c.ctx().runOnClient(mc -> mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND));
        }
        c.ctx().waitTicks(2);
        c.server().command("kill @e[name=own" + k + "]");
        c.ctx().waitTicks(6);
        if (hold) {
            c.ctx().runOnClient(mc -> mc.options.keyAttack.setDown(false));
        }
        c.ctx().waitTicks(3);
    }

    private static void stats(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobTicks", true).with(BC_CFG, "HudMobsLeft", true).with(BC_CFG, "HudCampLag", true)
                    .with(BC_CFG, "PartyMessage", true).with(BC_CFG, "PartyMessageAnyClass", false)
                    .with(BC_CFG, "PartyMessageLag", true);
            // The session's default tab shows him as an Archer, who only stood there is not camping (bloodcamp-nonmage-1123): he is the Mage here.
            showClass(c, HxKit.self(c), "Mage", "MAGE");
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            taggedHusk(c, "stat1", "Revoker 1M❤", -421.0, -417.5);
            taggedHusk(c, "stat2", "Revoker 1M❤", -417.5, -421.0);
            c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
            c.ctx().waitTicks(5);
            c.hx().chat("[BOSS] The Watcher: Let's see how you can handle this.");
            c.ctx().waitTicks(5);
            int sent0 = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "partyMessagesSent"));
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 10 + lead);
                return null;
            });
            c.waitUntil("the kill timer goes off", mc -> "WAITING_SPAWN".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
            c.onClient(mc -> Mod.staticCall(BC_STATS, "tripMobLandedForTest", -1));
            long t0 = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            c.ctx().waitTicks(20);
            c.server().command("kill @e[name=stat1]");
            c.waitUntil("the first kill is counted", mc -> (Long) Mod.staticCall(BC_STATS, "firstKillTicks") >= 0, 40);
            long first = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "firstKillTicks"));
            c.ctx().waitTicks(15);
            long atKill2 = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            c.server().command("kill @e[name=stat2]");
            c.ctx().waitTicks(25);
            long[] after = c.onClient(mc -> new long[]{(Long) Mod.staticCall(BC_STATS, "ticksLost")});
            c.ctx().waitTicks(20);
            long idle = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            @SuppressWarnings("unchecked")
            List<String> hud = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            c.ctx().waitTicks(3);
            String phase = c.onClient(mc -> (String) Mod.staticCall(BC_STATS, "phaseName"));
            boolean camped = c.onClient(mc -> (Boolean) Mod.staticCall(BC_STATS, "camped"));
            // The message went out at the clear line, before any EXTRA STATS; the summary line adds none.
            String msg = c.onClient(mc -> (String) Mod.staticCall(BC_STATS, "lastMessage"));
            int sent = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "partyMessagesSent")) - sent0;
            c.hx().chat("  > EXTRA STATS <");
            c.ctx().waitTicks(5);
            int sentAfter = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "partyMessagesSent")) - sent0;
            c.check(sentAfter == sent, "EXTRA STATS sent another party message: " + sent + " -> " + sentAfter);
            c.note(String.format(Locale.ROOT, "at KILL %d; first kill at %d (want ~20); after both kills %d (want ~35); 20"
                    + " idle ticks later %d; phase after the Watcher's last line %s; camped %s; HUD %s; message \"%s\", sent %d",
                    t0, first, after[0], idle, phase, camped, hud, msg, sent));
            c.check(first >= 17 && first <= 24, "the first kill was counted at " + first + " ticks, want about 20");
            c.note("count when the second kill was sent: " + atKill2);
            c.check(atKill2 >= first + 14 && after[0] >= atKill2 && after[0] <= atKill2 + 6, "with one blood mob alive the"
                    + " count went " + first + " -> " + atKill2 + " (15 ticks) -> " + after[0] + " after its kill, want +15 then"
                    + " stop within a few ticks of the kill");
            c.check(idle == after[0], "the count kept going with no blood mob alive: " + after[0] + " -> " + idle);
            c.check("DONE".equals(phase), "the Watcher's last line did not end the camp (phase " + phase + ")");
            c.check(hud.stream().anyMatch(l -> l.startsWith("Mob Ticks: " + after[0])), "the HUD does not show the count: "
                    + hud);
            c.check(camped, "he stood in the Blood Room after the kill timer and was not counted as camping");
            // bloodlost-1109: an in-room camp (mobs in view all along) is an exact figure, never "N+" / "at least N".
            c.check(hud.stream().noneMatch(l -> l.contains("+") || l.contains("unknown")) && msg != null
                    && !msg.contains("+") && !msg.contains("at least") && !msg.contains("unknown"),
                    "an in-room camp read as a lower bound or unknown: HUD " + hud + ", message \"" + msg + "\"");
            c.check(msg != null && msg.startsWith("Blood Camp: " + after[0] + " ticks lost") && msg.contains("server lag"),
                    "the party message is \"" + msg + "\"");
            c.check(sent == 1, "the party message went " + sent + " times, want once");
        } finally {
            clearDecoys(c);
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    // ---- 1102 (bloodleft-1102: Mobs Left from the Watcher's bar; player-model blood mobs' deaths) ----------------------

    private static final String WATCHER_BAR = "k560:watcher";

    @SuppressWarnings("unchecked")
    private static String mobsLeftLine(Session c) {
        List<String> hud = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
        for (String l : hud) {
            if (l.startsWith("Mobs Left: ")) {
                return l.substring("Mobs Left: ".length());
            }
        }
        return null;
    }

    private static void greet(Session c) {
        c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
        c.ctx().waitTicks(5);
        c.hx().chat("[BOSS] The Watcher: Let's see how you can handle this.");
        c.ctx().waitTicks(5);
        c.waitUntil("the camp starts", mc -> "WAITING_KILL".equals(Mod.staticCall(BC_STATS, "phaseName")), 40);
    }

    /** Sets the Watcher bar to value/max and returns the Mobs Left line the HUD shows once the client has it. */
    private static String barAt(Session c, int value, int max) {
        return barWalk(c, value, max, null);
    }

    /**
     * {@link #barAt}, reading the HUD every tick until the client's bar settles (the same reading 4 ticks running after
     * the server's packet can have arrived, at most 40 ticks): the server's packet and the client's 100 ms ease take a
     * variable few ticks. Every reading on the way goes into {@code seen} when given, so a walk can check none was LOW.
     */
    private static String barWalk(Session c, int value, int max, List<String> seen) {
        c.server().command("bossbar set " + WATCHER_BAR + " max " + max);
        c.server().command("bossbar set " + WATCHER_BAR + " value " + value);
        float want = value / (float) max;
        String last = null;
        int same = 0;
        for (int t = 0; t < 40; t++) {
            c.ctx().waitTicks(1);
            Object[] r = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "mobsLeftForTest"),
                    Mod.staticCall(BC_STATS, "watcherBarForTest")});
            String now = (String) r[0];
            if (seen != null) {
                seen.add(now);
            }
            boolean arrived = r[1] instanceof Float f && Math.abs(f - want) < 1e-4f;
            same = now != null && now.equals(last) && arrived ? same + 1 : 0;
            last = now;
            if (same >= 4) {
                break;
            }
        }
        return mobsLeftLine(c);
    }


    /**
     * killer560, 2026-11-02 (F7 solo, HUD "Mobs Left: 1+" with the Watcher's bar about 20% full): "if you can see that top
     * bar that is how many mobs are left. i dont want it to say 1 if one mob is on the ground unless that 1 mob is the
     * very last in the camp." A real server boss bar named "The Watcher" is driven through a whole F7 camp (16 mobs, the
     * wiki's 9 + tier) one mob at a time, and the HUD must read exactly the mobs left at every step, never "1" while more
     * than one is left; a part-drained step reads the higher count; with a 15-mob size the bar's own steps calibrate
     * the size; with no bar it says "?" rather than a low guess.
     */
    private static void watcherBar(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobsLeft", true)
                    .custom(() -> Mod.staticCall(BC_STATS, "setWatcherBarFloorForTest", "F7"),
                            () -> Mod.staticCall(BC_STATS, "setWatcherBarFloorForTest", ""));
            c.server().command("bossbar remove " + WATCHER_BAR);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            String none = mobsLeftLine(c);
            c.note("no Watcher bar, spawning not done: Mobs Left " + none);
            c.check("?".equals(none), "with no Watcher bar and mobs still to come Mobs Left read \"" + none + "\", want ?");

            c.server().command("bossbar add " + WATCHER_BAR + " \"The Watcher\"");
            c.server().command("bossbar set " + WATCHER_BAR + " color red");
            c.server().command("bossbar set " + WATCHER_BAR + " players @a");
            c.server().command("bossbar set " + WATCHER_BAR + " max 16");
            c.server().command("bossbar set " + WATCHER_BAR + " value 16");
            // Before any step the floor's default is shown: 15 on F7 since bcmobs-1125 (his real F7 camps are 15).
            c.waitUntil("the client shows the Watcher's bar", mc -> Mod.staticCall(BC_STATS, "watcherBarForTest") != null, 60);
            c.ctx().waitTicks(4);
            String full16 = mobsLeftLine(c);
            c.check("15".equals(full16), "a full F7 bar before any step read " + full16 + ", want the default 15");
            StringBuilder walk = new StringBuilder(String.valueOf(full16));
            for (int k = 15; k >= 0; k--) {
                List<String> seen = new ArrayList<>();
                String got = barWalk(c, k, 16, seen);
                int kk = k;
                List<String> low = seen.stream().filter(v -> v != null && !"?".equals(v) && Integer.parseInt(v) < kk).toList();
                c.check(low.isEmpty(), "on the way from " + (k + 1) + " to " + k + " of 16 Mobs Left read low: " + seen);
                walk.append(' ').append(got);
                c.check(got != null, "the HUD has no Mobs Left line at " + k + "/16");
                c.check(!(k > 1 && "1".equals(got)), "Mobs Left read 1 with " + k + " mobs left in the camp");
                c.check(Integer.toString(k).equals(got), "Mobs Left read " + got + " with the bar at " + k + "/16");
            }
            int size16 = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "watcherBarSizeForTest"));
            c.note("F7 camp of 16, one mob at a time: " + walk + "; calibrated size " + size16);
            c.check(size16 == 16, "the bar's steps calibrated the camp to " + size16 + ", want 16");

            // Part-drained steps read the higher count: 1.7 mobs is 2, 2.5 is 3, 1.1 is 2, exactly 1 is 1.
            String p17 = barAt(c, 17, 160);
            String p25 = barAt(c, 25, 160);
            String p11 = barAt(c, 11, 160);
            String p10 = barAt(c, 10, 160);
            c.note("part steps of 16: 1.7 -> " + p17 + ", 2.5 -> " + p25 + ", 1.1 -> " + p11 + ", 1.0 -> " + p10);
            c.check("2".equals(p17) && "3".equals(p25) && "2".equals(p11), "a part-drained step read low: 1.7 -> " + p17
                    + ", 2.5 -> " + p25 + ", 1.1 -> " + p11);
            c.check("1".equals(p10), "exactly one mob left read " + p10);

            // A camp of 15 (8 + floor): the first step calibrates the size from the bar.
            greet(c);
            String full15 = barAt(c, 15, 15);
            String at14 = barAt(c, 14, 15);
            int size15 = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "watcherBarSizeForTest"));
            String at2 = barAt(c, 2, 15);
            String at1 = barAt(c, 1, 15);
            c.note("camp of 15: full -> " + full15 + " (before any step), 14 -> " + at14 + " (size " + size15 + "), 2 -> "
                    + at2 + ", 1 -> " + at1);
            c.check(size15 == 15, "a bar stepping in fifteenths calibrated to " + size15 + ", want 15");
            c.check("14".equals(at14) && "2".equals(at2) && "1".equals(at1), "a camp of 15 read 14 -> " + at14 + ", 2 -> "
                    + at2 + ", 1 -> " + at1);
        } finally {
            c.server().command("bossbar remove " + WATCHER_BAR);
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-25: "for mob tracker it isnt the right number quite often". Hypixel sends the Watcher's bar rounded
     * to two decimals: his 55 real F7 camps read 0.93, 0.87, 0.8, 0.73, 0.67 ... 0.07 (k of 15), and the HUD read 16 at
     * the start, 11 at 0.67 (10 left), 5 at 0.27 (4), 8 at 0.47 (7) after fitting the camp to 17. Here the bar is driven
     * exactly that way (value round(100 k / 15) of max 100) through a whole camp, and Mobs Left must read k at every step
     * and calibrate the camp to 15; mid-ease readings may read the higher count, never lower.
     */
    private static void watcherBarRounded(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobsLeft", true)
                    .custom(() -> Mod.staticCall(BC_STATS, "setWatcherBarFloorForTest", "F7"),
                            () -> Mod.staticCall(BC_STATS, "setWatcherBarFloorForTest", ""));
            c.server().command("bossbar remove " + WATCHER_BAR);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            c.server().command("bossbar add " + WATCHER_BAR + " \"The Watcher\"");
            c.server().command("bossbar set " + WATCHER_BAR + " color red");
            c.server().command("bossbar set " + WATCHER_BAR + " players @a");
            String full = barAt(c, 100, 100);
            c.note("full bar before any step: Mobs Left " + full);
            c.check("15".equals(full), "a full F7 bar before any kill read " + full + ", want 15 (his F7 camps are 15)");
            StringBuilder walk = new StringBuilder(String.valueOf(full));
            int wrong = 0;
            for (int k = 14; k >= 0; k--) {
                int v = Math.round(100f * k / 15f);
                List<String> seen = new ArrayList<>();
                String got = barWalk(c, v, 100, seen);
                int kk = k;
                List<String> low = seen.stream().filter(x -> x != null && !"?".equals(x) && Integer.parseInt(x) < kk).toList();
                c.check(low.isEmpty(), "on the way to " + k + " of 15 (bar " + String.format(Locale.ROOT, "%.2f", v / 100.0) + ") Mobs Left read low: " + seen);
                walk.append(' ').append(v).append('=').append(got);
                if (!Integer.toString(k).equals(got)) {
                    wrong++;
                    c.check(false, "Mobs Left read " + got + " with the bar at " + String.format(Locale.ROOT, "%.2f", v / 100.0) + " (" + k + " of 15 left)");
                }
            }
            int size = c.onClient(mc -> (Integer) Mod.staticCall(BC_STATS, "watcherBarSizeForTest"));
            c.note("rounded F7 camp of 15: " + walk + "; calibrated size " + size + "; wrong steps " + wrong);
            c.check(size == 15, "the rounded bar calibrated the camp to " + size + ", want 15");
        } finally {
            c.server().command("bossbar remove " + WATCHER_BAR);
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-02: "blood camp hud should go away once boss is entered." The Blood Camp Stats HUD shows through
     * the camp, stays after "You have proven yourself" (Mob Ticks and Camp Lag; Mobs Left goes with the camp), and is gone
     * the moment the boss phase starts - here DungeonState's F7 boss state (its testkit override). The end-of-run stats still work in the boss.
     */
    @SuppressWarnings("unchecked")
    private static void hudBoss(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobTicks", true).with(BC_CFG, "HudMobsLeft", true).with(BC_CFG, "HudCampLag", true)
                    .with(BC_CFG, "PartyMessage", false);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 5 + lead);
                return null;
            });
            c.waitUntil("the kill timer goes off", mc -> "WAITING_SPAWN".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
            c.ctx().waitTicks(10);
            List<String> camp = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            c.ctx().waitTicks(3);
            List<String> cleared = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
            // DungeonState's F7 boss state, through its testkit override (simBossBegins only holds inside a running sim:
            // DungeonState's tick clears a boss phase while no F7/M7 floor is read off the scoreboard).
            boolean overrideWas = c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isSimOverrideActive"));
            if (!overrideWas) {
                c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "toggleSimOverride"));
            }
            c.ctx().waitTicks(2);
            Object[] boss = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "hudLinesForTest"),
                    Mod.staticCall("secrets.DungeonState", "isBossPhaseActive")});
            String msg = c.onClient(mc -> (String) Mod.staticCall(BC_STATS, "lastMessage"));
            c.note("camp: " + camp + "; after the last line: " + cleared + "; boss phase " + boss[1] + ": " + boss[0]
                    + "; end-of-run message \"" + msg + "\"");
            c.check(camp.size() == 3, "the HUD did not show all three lines during the camp: " + camp);
            c.check(!cleared.isEmpty() && cleared.stream().anyMatch(l -> l.startsWith("Mob Ticks: ")),
                    "the HUD went before the boss, at the camp's last line: " + cleared);
            c.check(Boolean.TRUE.equals(boss[1]), "the sim's boss start did not start the boss phase - nothing was tested");
            c.check(((List<String>) boss[0]).isEmpty(), "the HUD stayed up in the boss: " + boss[0]);
            c.check(msg != null && msg.startsWith("Blood Camp: "), "the end-of-run stats stopped in the boss: " + msg);
        } finally {
            c.onClient(mc -> {
                if ((Boolean) Mod.staticCall("secrets.DungeonState", "isSimOverrideActive")) {
                    Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                }
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /** Predict End Camp Time lives in the Blood Camp card as a Camp Ends line of the camp HUD (Watcher Helper stays off): present with the switch on, absent off. */
    @SuppressWarnings("unchecked")
    private static void predictEndHud(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobsLeft", true).with(BC_CFG, "PartyMessage", false).with(BC_CFG, "PredictEnd", true);
            c.check(!((Boolean) c.onClient(mc -> Mod.call(Mod.cfg("splittimers.WatcherHelperConfig"), "isEnabled"))), "Watcher Helper is on, so the case proves nothing");
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            List<String> on = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
            c.note("camp HUD with Predict End Camp Time on: " + on);
            c.check(on.stream().anyMatch(l -> l.matches("Camp Ends: ~[0-9]+s")), "no plain Camp Ends line in the camp HUD: " + on);
            c.check(on.stream().noneMatch(l -> l.contains("est.")), "an est. range is still drawn in the camp HUD: " + on);
            List<String> preview = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "lines", true));
            c.check(preview.contains("Camp Ends: ~23s") && preview.stream().noneMatch(l -> l.contains("est.")), "HUD editor preview: " + preview);
            s.with(BC_CFG, "PredictEnd", false);
            List<String> off = c.onClient(mc -> (List<String>) Mod.staticCall(BC_STATS, "hudLinesForTest"));
            c.check(off.stream().noneMatch(l -> l.startsWith("Camp Ends")), "Camp Ends line with the switch off: " + off);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    private static final int NPC_ID_BASE = 1_902_200;
    private static final double[][] NPC_AT = {{-421.5, -417.5}, {-417.5, -421.5}, {-420.5, -421.5}};

    /**
     * killer560, 2026-11-02: "i killed mobs and for some reason the counter kept ticking for about 6s after i killed the
     * first 4 with no mobs spawned." Three of those four were player-model NPCs. Hypixel kills a mob with a death event
     * (entity event 3); vanilla only zeroes health on that for a non-player, so the NPC stayed alive on the client. Here
     * three player-model blood mobs (version-2 UUIDs, in the Blood Room) get the real death packet one by one through the
     * client's own packet handler and stay in the level, alive as far as vanilla is concerned, exactly as on Hypixel:
     * Mobs Left must drop on each kill and Mob Ticks must stop counting once none is left.
     */
    private static void npcDeaths(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobTicks", true).with(BC_CFG, "HudMobsLeft", true);
            c.server().command("bossbar remove " + WATCHER_BAR);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            c.onClient(mc -> {
                for (int i = 0; i < NPC_AT.length; i++) {
                    long msb = (java.util.UUID.randomUUID().getMostSignificantBits() & ~0xF000L) | 0x2000L;
                    net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level,
                            new com.mojang.authlib.GameProfile(new java.util.UUID(msb, java.util.UUID.randomUUID()
                                    .getLeastSignificantBits()), "BloodNpc" + i));
                    p.setId(NPC_ID_BASE + i);
                    p.setPos(NPC_AT[i][0], 151, NPC_AT[i][1]);
                    mc.level.addEntity(p);
                }
                return null;
            });
            c.waitUntil("Blood Camp tags the three player-model NPCs", mc -> bloodIds(mc).containsAll(
                    List.of(NPC_ID_BASE, NPC_ID_BASE + 1, NPC_ID_BASE + 2)), 60);
            String before = mobsLeftLine(c);
            c.hx().chat("[BOSS] The Watcher: That will be enough for now.");
            c.ctx().waitTicks(3);
            String three = mobsLeftLine(c);
            c.note("Mobs Left with no bar: " + before + " while mobs are due, " + three + " after the last one was sent");
            c.check("?".equals(before), "with mobs still due and no bar Mobs Left read " + before + ", want ?");
            c.check("3".equals(three), "three blood mobs alive and none due read " + three);
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 5 + lead);
                return null;
            });
            c.waitUntil("the kill timer goes off", mc -> "WAITING_SPAWN".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
            c.onClient(mc -> Mod.staticCall(BC_STATS, "tripMobLandedForTest", -1));
            c.ctx().waitTicks(10);
            StringBuilder trail = new StringBuilder();
            for (int i = 0; i < NPC_AT.length; i++) {
                int id = NPC_ID_BASE + i;
                c.onClient(mc -> {
                    net.minecraft.world.entity.Entity e = mc.level.getEntity(id);
                    mc.getConnection().handleEntityEvent(new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(e,
                            (byte) 3));
                    return null;
                });
                c.ctx().waitTicks(2);
                int want = NPC_AT.length - 1 - i;
                Object[] r = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "aliveForTest"),
                        Mod.staticCall(BC_STATS, "phaseName"), mc.level.getEntity(id) != null && mc.level.getEntity(id).isAlive()});
                String left = mobsLeftLine(c);
                trail.append(String.format(Locale.ROOT, "kill %d: alive %s, Mobs Left %s, phase %s, vanilla isAlive %s; ", i + 1,
                        r[0], left, r[1], r[2]));
                c.check(Boolean.TRUE.equals(r[2]), "the client took the death event as a death by itself, so this did not test"
                        + " the player-model case: " + trail);
                c.check(Integer.valueOf(want).equals(r[0]), "after kill " + (i + 1) + " Blood Camp counts " + r[0] + " alive, want "
                        + want);
                c.check(Integer.toString(want).equals(left), "after kill " + (i + 1) + " Mobs Left read " + left + ", want " + want);
                c.check("ALIVE".equals(r[1]), "the first kill did not end the first-kill wait (phase " + r[1] + ")");
                if (i < NPC_AT.length - 1) {
                    long a = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
                    c.ctx().waitTicks(10);
                    long b = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
                    trail.append("ticks ").append(a).append("->").append(b).append("; ");
                    c.check(b - a >= 8, "with " + want + " blood mob(s) alive Mob Ticks went " + a + " -> " + b + " in 10 ticks");
                }
            }
            long t0 = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            c.ctx().waitTicks(40);
            long t1 = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            @SuppressWarnings("unchecked")
            java.util.Set<Integer> dead = c.onClient(mc -> (java.util.Set<Integer>) Mod.staticCall(BC, "deadIds"));
            boolean stillThere = c.onClient(mc -> mc.level.getEntity(NPC_ID_BASE) != null);
            c.note(trail + "after the last kill " + t0 + " -> " + t1 + " over 40 ticks with the dead NPCs still in the level ("
                    + stillThere + "); dead ids " + dead);
            c.check(stillThere, "the dead NPCs left the level, so nothing tested that a dead one stops counting");
            c.check(t1 == t0, "Mob Ticks kept counting with every blood mob dead: " + t0 + " -> " + t1);
        } finally {
            c.onClient(mc -> {
                for (int i = 0; i < NPC_AT.length; i++) {
                    net.minecraft.world.entity.Entity e = mc.level.getEntity(NPC_ID_BASE + i);
                    if (e != null) {
                        e.discard();
                    }
                }
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }


    // ---- Dungeon ESP (STARRED MOB HIGHLIGHT) ----

    private static void felSkull(Session c, String tag, double x, double z) {
        c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 151 %.2f {Tags:[\"bcdecoy\",\"%s\"],Invisible:1b,"
                + "NoGravity:1b,equipment:{head:{id:\"minecraft:skeleton_skull\",count:1}}}", x, z, tag));
    }

    private static int taggedEntity(Minecraft mc, String scoreTag) {
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.decoration.ArmorStand st && st.isInvisible()
                    && !st.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty()
                    && Math.abs(st.getX() - FEL_AT.get(scoreTag)[0]) < 0.1 && Math.abs(st.getZ() - FEL_AT.get(scoreTag)[1]) < 0.1) {
                return e.getId();
            }
        }
        return -1;
    }

    private static final Map<String, double[]> FEL_AT = Map.of("felA", new double[]{-420.5, -421.5},
            "felB", new double[]{-410.5, -410.5});

    /**
     * killer560, 2026-11-01: Fel skulls by starred mobs first; once the starred mobs and predicted Fels are dead, the other
     * skulls; none once the room is clear. A starred zombie with a Fel skull 2 blocks away (predicted) and one 14 blocks
     * away (not), off the map (the room is the 32x32 cell; its cleared state goes through the test hook).
     */
    private static void fels(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean[] was = c.onClient(mc -> new boolean[]{(Boolean) Mod.call(Mod.cfg(ESP_CFG), "getFelSkullsRaw"),
                    (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getStarredMobsRaw")});
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setFelSkulls", true),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setFelSkulls", was[0]))
                    .custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", true),
                            () -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", was[1]))
                    .custom(() -> Mod.staticCall(ESP, "setTestRoomCleared", -420.5, -421.5, false),
                            () -> Mod.staticCall(ESP, "setTestRoomCleared", -420.5, -421.5, false));
            c.hx().removeStands(); // no Watcher: nothing here is the Blood Room
            stand(c, AWAY_YAW, 10f);
            int pink = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getFelColor"));
            c.server().command("summon zombie -422.5 151 -421.5 {Tags:[\"bcstar\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"starz\"}");
            c.server().command("summon armor_stand -422.5 152 -421.5 {Tags:[\"bcstar\"],Invisible:1b,NoGravity:1b,"
                    + "CustomNameVisible:1b,CustomName:\"✯ Zombie 100❤\"}");
            felSkull(c, "felA", -420.5, -421.5);
            felSkull(c, "felB", -410.5, -410.5);
            c.ctx().waitTicks(20);
            Object[] a = c.onClient(mc -> new Object[]{drawn(mc).get(taggedEntity(mc, "felA")),
                    drawn(mc).get(taggedEntity(mc, "felB")), taggedEntity(mc, "felA"), taggedEntity(mc, "felB")});
            c.note("with the starred zombie alive: Fel by it " + a[0] + ", lone Fel " + a[1] + " (ids " + a[2] + ", " + a[3]
                    + "); pink " + Integer.toHexString(pink));
            c.check((Integer) a[2] >= 0 && (Integer) a[3] >= 0, "the Fel skulls never reached the client - nothing was tested");
            c.check(Integer.valueOf(pink).equals(a[0]), "the Fel skull beside the starred mob was not highlighted");
            c.check(a[1] == null, "a lone Fel skull away from any starred mob was highlighted while the pack lived");
            c.server().command("kill @e[tag=bcstar]");
            c.server().command("kill @e[tag=felA]");
            c.ctx().waitTicks(20);
            Object[] b = c.onClient(mc -> new Object[]{drawn(mc).get(taggedEntity(mc, "felB")),
                    Mod.staticCall(ESP, "lastOtherFelsDrawn")});
            c.note("starred mob and its Fel dead, room not cleared: lone Fel " + b[0] + ", other Fels drawn " + b[1]);
            c.check(Integer.valueOf(pink).equals(b[0]), "with the room's starred mobs dead the other Fel skull was not shown");
            c.onClient(mc -> Mod.staticCall(ESP, "setTestRoomCleared", -420.5, -421.5, true));
            c.ctx().waitTicks(10);
            Object cleared = c.onClient(mc -> drawn(mc).get(taggedEntity(mc, "felB")));
            c.note("room cleared: lone Fel " + cleared);
            c.check(cleared == null, "the Fel skull was still highlighted after the room was cleared");
        } finally {
            clearDecoys(c);
        }
    }

    /**
     * killer560, 2026-11-01: "it seems to be missing mobs that are slightly far away". A starred zombie whose star name tag
     * goes away (as a stand does past the server's misc tracking range) must stay highlighted while it lives.
     */
    private static void starredMemory(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getStarredMobsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", was));
            c.hx().removeStands();
            stand(c, AWAY_YAW, 10f);
            int star = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getStarredColor"));
            c.server().command("summon zombie -422.5 151 -421.5 {Tags:[\"bcstar\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"starz\"}");
            c.server().command("summon armor_stand -422.5 152 -421.5 {Tags:[\"bcstar\",\"bcstartag\"],Invisible:1b,"
                    + "NoGravity:1b,CustomNameVisible:1b,CustomName:\"✯ Zombie 100❤\"}");
            c.ctx().waitTicks(15);
            Object before = c.onClient(mc -> drawn(mc).get(clientId(mc, "starz")));
            c.server().command("kill @e[tag=bcstartag]");
            c.ctx().waitTicks(15);
            Object after = c.onClient(mc -> drawn(mc).get(clientId(mc, "starz")));
            c.note("starred zombie with its star tag: " + before + "; tag gone: " + after + "; starred " + Integer.toHexString(star));
            c.check(Integer.valueOf(star).equals(before), "control: the starred zombie was not highlighted with its tag");
            c.check(Integer.valueOf(star).equals(after), "the starred zombie lost its highlight when its name tag went away");
        } finally {
            clearDecoys(c);
        }
    }

    /**
     * mobespscan-1105: Mob ESP built every named armor stand's name into a String every tick.
     * Run with -PperfProbe for the MB/min figures and ceiling. A room of 30 starred mobs, 40
     * named and 40 unnamed decoration stands stands still for 200 ticks: the ESP may read the 70 names once, not 14000
     * times (MobEspFeature.nameReadsForTest), and with -PperfProbe its tick + render stay under 6 MB/min (reported always).
     * Behavior: a stand whose name turns starred highlights its mob within 4 ticks (the line-of-sight cache) of the client
     * seeing the new name, a new starred pair within 2 ticks of the client seeing it, and a killed mob is no longer drawn
     * within 2 ticks.
     */
    private static void espScan(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getStarredMobsRaw"));
            boolean felWas = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getFelSkullsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setStarredMobs", was));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setFelSkulls", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setFelSkulls", felWas));
            c.hx().removeStands();
            stand(c, AWAY_YAW, 10f);
            int star = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getStarredColor"));
            for (int i = 0; i < 30; i++) {
                double x = -428.5 + (i % 10), z = -426.5 + (i / 10);
                c.server().command(String.format(Locale.ROOT, "summon zombie %.1f 151 %.1f {Tags:[\"bcstar\"],NoAI:1b,"
                        + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"scan%d\"}", x, z, i));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.1f 152 %.1f {Tags:[\"bcstar\"],"
                        + "Invisible:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"✯ Zombie %d❤\"}", x, z, 100 + i));
            }
            for (int i = 0; i < 80; i++) {
                double x = -428.5 + (i % 10), z = -431.5 + (i / 10) * 0.5;
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.1f 151 %.1f {Tags:[\"bcdecoy\"],"
                        + "NoGravity:1b%s}", x, z, i < 40 ? ",CustomName:\"Decor " + i + "\"" : ""));
            }
            c.ctx().waitTicks(20);
            int stands = c.onClient(mc -> {
                int n = 0;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.decoration.ArmorStand) n++;
                }
                return n;
            });
            boolean probe = c.onClient(mc -> (Boolean) Mod.staticCall("perfprobe.PerfProbe", "enabled"));
            if (probe) {
                c.onClient(mc -> Mod.staticCall("perfprobe.PerfProbe", "reset"));
            }
            int reads0 = nameReads(c);
            int drawn0 = c.onClient(mc -> drawn(mc).size());
            c.ctx().waitTicks(200);
            int reads1 = nameReads(c);
            int reads = reads0 < 0 || reads1 < 0 ? -1 : reads1 - reads0;
            String snap = probe ? c.onClient(mc -> (String) Mod.staticCall("perfprobe.PerfProbe", "snapshot")) : "";
            // [calls, ns, bytes] of the tick and of the render callback
            long[] tick = new long[3], frame = new long[3];
            for (String line : snap.split("\n")) {
                String[] f = line.split("\t");
                if (f.length >= 6 && f[0].startsWith("mobesp.MobEspFeature ")) {
                    long[] t = f[0].contains("Tick") ? tick : frame;
                    t[0] += Long.parseLong(f[2]);
                    t[1] += Long.parseLong(f[3]);
                    t[2] += Long.parseLong(f[4]);
                }
            }
            // Per minute at 20 ticks/s, and the render at 60 frames/s (it allocates per frame, so a raw total moves with the FPS).
            double tickMb = tick[2] / (double) Math.max(1, tick[0]) * 1200 / 1e6;
            double frameMb = frame[2] / (double) Math.max(1, frame[0]) * 3600 / 1e6;
            c.note(stands + " armor stands on the client, " + drawn0 + " highlighted; " + reads + " name reads in 200 ticks"
                    + (probe ? String.format(Locale.ROOT, "; Mob ESP tick %.2f MB/min (%d B, %d us a tick over %d), render "
                    + "%.2f MB/min at 60 FPS (%d B, %d us a frame over %d)", tickMb, tick[2] / Math.max(1, tick[0]),
                    tick[1] / 1000 / Math.max(1, tick[0]), tick[0], frameMb, frame[2] / Math.max(1, frame[0]),
                    frame[1] / 1000 / Math.max(1, frame[0]), frame[0]) : " (no -PperfProbe: MB/min not measured)"));

            // A plain-named stand turns starred: its mob is drawn within 2 ticks of the client seeing the name.
            c.server().command("summon zombie -422.5 151 -421.5 {Tags:[\"bcstar\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"scanr\"}");
            c.server().command("summon armor_stand -422.5 152 -421.5 {Tags:[\"bcstar\",\"bcscanr\"],Invisible:1b,"
                    + "NoGravity:1b,CustomNameVisible:1b,CustomName:\"Zombie 100❤\"}");
            c.ctx().waitTicks(10);
            Object plain = c.onClient(mc -> drawn(mc).get(clientId(mc, "scanr")));
            c.server().command("data merge entity @e[tag=bcscanr,limit=1] {CustomName:\"✯ Zombie 100❤\"}");
            int renameLag = ticksUntilDrawn(c, "scanr", "✯ Zombie 100❤", star);
            // A new starred pair: drawn within 2 ticks of the client seeing its stand.
            c.server().command("summon zombie -421.5 151 -422.5 {Tags:[\"bcstar\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"scann\"}");
            c.server().command("summon armor_stand -421.5 152 -422.5 {Tags:[\"bcstar\"],Invisible:1b,"
                    + "NoGravity:1b,CustomNameVisible:1b,CustomName:\"✯ Zombie 200❤\"}");
            int loadLag = ticksUntilDrawn(c, "scann", "✯ Zombie 200❤", star);
            // Killed with its tag, as Hypixel removes both: no longer drawn within 2 ticks of dying on the client. (With the
            // tag left standing the dying body stays drawn until it is removed, on the base jar too.)
            int id = c.onClient(mc -> clientId(mc, "scann"));
            c.server().command("kill @e[name=scann]");
            c.server().command("kill @e[type=armor_stand,name=\"✯ Zombie 200❤\"]");
            int goneAt = -1;
            int deathLag = -1;
            for (int t = 0; t < 60 && deathLag < 0; t++) {
                c.ctx().waitTicks(1);
                int[] st = c.onClient(mc -> {
                    net.minecraft.world.entity.Entity e = mc.level.getEntity(id);
                    return new int[]{e == null || !e.isAlive() || e.isRemoved() ? 1 : 0, drawn(mc).containsKey(id) ? 1 : 0};
                });
                if (st[0] == 1 && goneAt < 0) goneAt = t;
                if (goneAt >= 0 && st[1] == 0) deathLag = t - goneAt;
                if (goneAt >= 0 && t - goneAt > 5) break;
            }
            c.note("plain-named mob highlighted: " + plain + "; ticks to highlight after rename " + renameLag
                    + ", after load " + loadLag + ", to drop after death " + deathLag);
            c.check(stands >= 100, "the stands never reached the client - nothing was tested");
            c.check(drawn0 >= 25, "control: the starred mobs were not highlighted (" + drawn0 + " of 30)");
            if (probe) {
                c.check(tick[0] >= 150 && frame[0] > 0, "the probe saw no Mob ESP tick or render - nothing was measured");
                c.check(tickMb < TICK_MB_MAX, String.format(Locale.ROOT, "Mob ESP's tick allocates %.2f MB/min standing "
                        + "still (ceiling %.1f)", tickMb, TICK_MB_MAX));
                c.check(frameMb < FRAME_MB_MAX, String.format(Locale.ROOT, "Mob ESP's render allocates %.2f MB/min at 60 FPS "
                        + "(ceiling %.1f; BoxBatch copied its array per draw: base 7.0-7.4)", frameMb, FRAME_MB_MAX));
            }
            c.check(reads >= 0 && reads <= 10, "Mob ESP read stand names " + reads
                    + " times in 200 ticks with nothing renamed (once each is 0; -1 = no nameReadsForTest hook)");
            c.check(id >= 0, "the new starred mob never reached the client - nothing was tested");
            c.check(plain == null, "control: a mob under a stand with no star was highlighted");
            // The line-of-sight answer is cached for up to 4 ticks (MobEspFeature.LOS_REFRESH_TICKS), so a mob first seen
            // while plain-named can wait that long: the base jar (4e2daf09b, reads every name every tick) showed 3 too.
            c.check(renameLag >= 0 && renameLag <= 4, "a stand renamed to a starred tag was not highlighted within 4 ticks ("
                    + renameLag + ")");
            c.check(loadLag >= 0 && loadLag <= 2, "a new starred mob was not highlighted within 2 ticks (" + loadLag + ")");
            c.check(goneAt >= 0, "the killed mob never died on the client - nothing was tested");
            c.check(deathLag >= 0 && deathLag <= 2, "a killed starred mob was still drawn 2 ticks after it died (" + deathLag + ")");
        } finally {
            clearDecoys(c);
        }
    }

    /** 1105-esp-scan's ceiling on Mob ESP's tick garbage, MB/min (base 4e2daf09b: 31.8-34.3; mobespscan-1105: 6.5-6.7). */
    private static final double TICK_MB_MAX = 12.0;
    /** 1105-esp-scan's ceiling on Mob ESP's render garbage, MB/min at 60 FPS (boxbatch-1105). */
    private static final double FRAME_MB_MAX = 4.5;

    /** MobEspFeature.nameReadsForTest, or -1 on a jar without it (the base jar of mobespscan-1105). */
    private static int nameReads(Session c) {
        return c.onClient(mc -> {
            try {
                return (Integer) Mod.staticCall(ESP, "nameReadsForTest");
            } catch (RuntimeException | AssertionError e) {
                return -1;
            }
        });
    }

    /** Ticks from the client first reading {@code tag} on a stand to {@code mob} being drawn in {@code color}; -1 if never. */
    private static int ticksUntilDrawn(Session c, String mob, String tag, int color) {
        int seenAt = -1;
        for (int t = 0; t < 60; t++) {
            boolean[] st = c.onClient(mc -> {
                boolean seen = false;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.decoration.ArmorStand && e.getCustomName() != null
                            && tag.equals(e.getCustomName().getString())) {
                        seen = true;
                    }
                }
                return new boolean[]{seen, Integer.valueOf(color).equals(drawn(mc).get(clientId(mc, mob)))};
            });
            if (st[0] && seenAt < 0) seenAt = t;
            if (seenAt >= 0) {
                Object[] d = c.onClient(mc -> {
                    int id = clientId(mc, mob);
                    return new Object[]{id, drawn(mc).get(id)};
                });
                c.note(mob + " +" + (t - seenAt) + " ticks: mob #" + d[0] + " drawn " + d[1]);
            }
            if (seenAt >= 0 && st[1]) return t - seenAt;
            if (seenAt >= 0 && t - seenAt > 5) return 99;
            c.ctx().waitTicks(1);
        }
        return -1;
    }

    /** killer560, 2026-11-01: "Add an option for mimic highlight as well." A trapped chest in range is drawn; a baby zombie
     *  (the Mimic) is drawn; once the mimic stands by its chest the chest is no longer drawn. */
    private static void mimic(Session c) {
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getMimicRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setMimic", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setMimic", was));
            c.hx().removeStands();
            stand(c, 0f, 0f);
            int purple = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getMimicColor"));
            c.server().command("setblock -419 151 -414 minecraft:trapped_chest");
            c.ctx().waitTicks(25);
            int chests = c.onClient(mc -> (Integer) Mod.staticCall(ESP, "chestTargetCount"));
            c.server().command("summon zombie -425.5 151 -421.5 {Tags:[\"bcdecoy\"],IsBaby:1b,NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Invulnerable:1b,CustomName:\"mimicz\"}");
            c.ctx().waitTicks(10);
            Object mimicColor = c.onClient(mc -> drawn(mc).get(clientId(mc, "mimicz")));
            c.server().command("tp @e[name=mimicz] -418.5 151 -415.5");
            c.ctx().waitTicks(25);
            int chestsAfter = c.onClient(mc -> (Integer) Mod.staticCall(ESP, "chestTargetCount"));
            c.note("trapped chest drawn " + chests + "; mimic color " + mimicColor + " (purple " + Integer.toHexString(purple)
                    + "); chests drawn once the mimic is beside it " + chestsAfter);
            c.check(chests >= 1, "the trapped chest was not highlighted");
            c.check(Integer.valueOf(purple).equals(mimicColor), "the mimic was not highlighted");
            c.check(chestsAfter == 0, "the trapped chest stayed highlighted after its mimic came out");
        } finally {
            clearDecoys(c);
            c.server().command("setblock -419 151 -414 minecraft:air");
        }
    }

    // ---- bloodcamp2-1102 ---------------------------------------------------------------------------------------------

    /** The Watcher on the east side of his tile (-7, -7): 24 blocks from a skull on the west side of the same tile. */
    private static final double[] WATCHER_EAST = {-397.5, 151, -412.5};

    private static long tileOf(double coord) {
        return Math.round((coord + 185.0) / 32.0);
    }

    /**
     * A blood mob's skull stand at (x, 151, z) moved east three times, 1.2 blocks a tick, as a trip leaves its wall. Returns
     * whether Blood Camp tracked the trip (a predicted landing spot) within 40 ticks. The stand is removed after.
     */
    private static boolean skullTrip(Session c, double x, double z) {
        String mobTex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "MOB_SKULL_TEXTURES")));
        String uuid = c.hx().stand(x, 151.0, z, null, "marker", false, "invisible", false, "helmet", head(mobTex));
        try {
            c.ctx().waitTicks(10);
            for (int i = 0; i < 3; i++) {
                c.hx().call("entity.nudge", "uuid", uuid, "dx", 1.2);
                c.ctx().waitTicks(1);
            }
            for (int i = 0; i < 40; i++) {
                if (c.onClient(mc -> endVector() != null)) {
                    return true;
                }
                c.ctx().waitTicks(1);
            }
            return false;
        } finally {
            c.hx().call("entity.remove", "uuid", uuid);
            c.ctx().waitTicks(5);
        }
    }

    /**
     * Owner's F7 camp, 2026-11-02 (bloodcamp-owner-run2-1102.log): "the blood camp solver missed a wall spawn". A mob landed
     * with no trip tracked for it, 6 ticks after a trip from the far wall started. The Watcher flies to the case of the mob
     * he picks, and the room's cases are 24 blocks apart; the trip gate was 20 blocks from the Watcher. Here the Watcher is
     * on the east side of his room tile and a skull leaves the west side, 24 blocks off: its trip must be tracked. A skull
     * one tile over and 48 blocks off must not be, and the same skull 6 blocks from the Watcher is (control).
     */
    private static void wallSpawn(Session c) {
        double sx = -421.0;
        double sz = -417.5;
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_EAST);
            stand(c, 0f, 0f);
            double far = Math.sqrt(Math.pow(sx - WATCHER_EAST[0], 2) + Math.pow(sz - WATCHER_EAST[2], 2));
            boolean sameTile = tileOf(sx) == tileOf(WATCHER_EAST[0]) && tileOf(sz) == tileOf(WATCHER_EAST[2]);
            c.check(far > 20.0 && sameTile, String.format(Locale.ROOT, "layout: the skull is %.1f blocks from the Watcher"
                    + " (same tile %s) - nothing tested", far, sameTile));
            boolean wall = skullTrip(c, sx, sz);
            double out = Math.sqrt(Math.pow(-446.0 - WATCHER_EAST[0], 2) + Math.pow(sz - WATCHER_EAST[2], 2));
            boolean otherTile = skullTrip(c, -446.0, sz);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            boolean near = skullTrip(c, sx, sz);
            c.note(String.format(Locale.ROOT, "skull %.1f blocks from the Watcher in his tile: tracked %s; skull one tile over"
                    + " %.1f blocks off (tile %d): tracked %s; control, Watcher beside it: tracked %s", far, wall, out,
                    tileOf(-446.0), otherTile, near));
            c.check(near, "control: a skull 6 blocks from the Watcher was not tracked - nothing tested");
            c.check(wall, String.format(Locale.ROOT, "a wall skull %.1f blocks from the Watcher, inside his Blood Room tile, was"
                    + " not tracked (the missed wall spawn)", far));
            c.check(!otherTile, "a skull one room tile away, 48 blocks from the Watcher, was tracked as a blood mob trip");
        } finally {
            c.hx().removeStands();
        }
    }

    /**
     * Owner's F7 camp, 2026-11-02: "Trigger Bot clicks were very delayed". His log: Hypixel removes a mob's skull stand
     * around the tick the mob appears, often before it; the trip went with its stand, so 9 of the camp's 16 mobs were found
     * only by a room scan that ran every 5 ticks (every one tagged on a multiple of 5), and the Trigger Bot had no target
     * until then. (a) A player-model NPC added on a tick 1 past a multiple of 5 must be a blood mob within 2 ticks.
     * (b) A trip whose stand the server removes at the due tick, its mob appearing on the spot one tick later, must still
     * tag that mob within 1 tick of the client having it, and (cheat) the Trigger Bot must click it within 2 ticks and the
     * server must see the attack.
     */
    private static void tagLatency(Session c) {
        boolean cheat = Mod.isCheat();
        int npc = NPC_ID_BASE + 10;
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            // (a) - Trigger Bot off: this NPC exists on the client only, nothing may be sent at it.
            long added = -1;
            for (int i = 0; i < 12 && added < 0; i++) {
                added = c.onClient(mc -> {
                    long g = mc.level.getGameTime();
                    if (Math.floorMod(g, 5) != 1) {
                        return -1L;
                    }
                    long msb = (java.util.UUID.randomUUID().getMostSignificantBits() & ~0xF000L) | 0x2000L;
                    net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level,
                            new com.mojang.authlib.GameProfile(new java.util.UUID(msb, java.util.UUID.randomUUID()
                                    .getLeastSignificantBits()), "LatencyNpc"));
                    p.setId(npc);
                    p.setPos(NPC_AT[0][0], 151, NPC_AT[0][1]);
                    mc.level.addEntity(p);
                    return g;
                });
                if (added < 0) {
                    c.ctx().waitTicks(1);
                }
            }
            c.check(added >= 0, "never found a tick 1 past a multiple of 5 to add the NPC on - nothing tested");
            long seen = -1;
            for (int i = 0; i < 15 && seen < 0 && added >= 0; i++) {
                c.ctx().waitTicks(1);
                seen = c.onClient(mc -> bloodIds(mc).contains(npc) ? mc.level.getGameTime() : -1L);
            }
            c.onClient(mc -> {
                net.minecraft.world.entity.Entity e = mc.level.getEntity(npc);
                if (e != null) {
                    e.discard();
                }
                return null;
            });
            c.note("player-model NPC added at game time " + added + ", a blood mob by game time " + seen
                    + (seen >= 0 ? " (" + (seen - added) + " ticks)" : " (never)"));
            c.check(seen >= 0 && seen - added <= 2, "a player-model NPC in the Blood Room took " + (seen < 0 ? "forever"
                    : (seen - added) + " ticks") + " to become a blood mob (want 2 or fewer)");
            c.ctx().waitTicks(10);

            // (b)
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            }
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall(BC_MT, "isFirstSpawns"));
            int dueTick = (int) Math.ceil((firstWave ? 40 : 0) + 38 + 0.8);
            nextRemoveStandAt = dueTick;
            nextSummonDelay = 4; // summoned at dueTick + 1
            int[] at = {-1, -1, -1, -1}; // client tick index the husk was seen, tagged, first clicked after; clicks when seen
            long since = c.hx().head();
            Trip t = trip(c, Mob.HURTABLE, true, 25, (tick, mc) -> {
                int id = clientId(mc, "blood");
                int clicks = (Integer) Mod.staticCall(BC, "triggerClicks");
                if (id >= 0 && at[0] < 0) {
                    at[0] = tick;
                    at[3] = clicks;
                }
                if (id >= 0 && at[1] < 0 && bloodIds(mc).contains(id)) {
                    at[1] = tick;
                }
                if (at[0] >= 0 && at[2] < 0 && clicks > at[3]) {
                    at[2] = tick;
                }
            });
            long attacks = namedAttacks(c, since, "blood");
            c.note("stand removed at trip tick " + dueTick + ", husk summoned " + (dueTick + 1) + ": seen at " + at[0]
                    + ", tagged at " + at[1] + ", first click after it appeared at " + at[2] + ", server attacks on it "
                    + attacks + "; " + fmt(t));
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            c.check(at[0] >= 0, "the husk never reached the client - nothing was tested");
            c.check(at[1] >= 0 && at[1] - at[0] <= 1, "the mob that appeared on a landed trip's spot after its stand was"
                    + " removed was " + (at[1] < 0 ? "never" : "only " + (at[1] - at[0]) + " ticks later") + " a blood mob");
            if (cheat) {
                c.check(at[2] >= 0 && at[2] - at[0] <= 2, "the Trigger Bot clicked the landed mob " + (at[2] < 0 ? "never"
                        : (at[2] - at[0]) + " ticks after it appeared") + " (want 2 or fewer)");
                c.check(attacks >= 1, "the server never saw an attack on the landed mob");
            } else {
                c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: something clicked");
            }
        } finally {
            nextRemoveStandAt = null;
            nextSummonDelay = null;
            c.hx().removeStands();
        }
    }

    /**
     * Owner's F7 camp, 2026-11-02: "the Watcher's orbiting eye skull was highlighted as a mob". His log: zombie #330210, one
     * of two zombies with ids just after the Watcher's (#330208), passed a trip's landing spot 13 ticks before the mob and
     * was "tagged by trip landing". Here, during a trip whose mob arrives a tick before it is due, two Watchful Eyes sit on
     * the landing spot from its first tick: one a zombie spawned with the Watcher (the id right after his), the other a
     * zombie under a "[Lv1] Watchful Eye" name tag. Neither may ever be a blood mob or be drawn by Blood Mobs ESP; the real
     * mob must be both (and, cheat, be the one the Trigger Bot hits).
     */
    private static void watchfulEye(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ESP_CFG), "getBloodMobsRaw"));
            s.custom(() -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", true),
                    () -> Mod.call(Mod.cfg(ESP_CFG), "setBloodMobs", was));
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            int red = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(ESP_CFG), "getBloodColor"));
            // The Watcher and eye A in one go, as Hypixel spawns them.
            c.hx().removeStands();
            c.ctx().waitTicks(3);
            String tex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "WATCHER_SKULL_TEXTURES")));
            c.hx().stand(WATCHER_IN[0], WATCHER_IN[1], WATCHER_IN[2], null, "marker", false, "invisible", false, "helmet",
                    head(tex));
            c.server().command(String.format(Locale.ROOT, "summon zombie %.2f 151 %.2f {Tags:[\"bceye\"],NoAI:1b,NoGravity:1b,"
                    + "Silent:1b,PersistenceRequired:1b,Invulnerable:1b,CustomName:\"xeyea\"}", WATCHER_IN[0] + 2, WATCHER_IN[2]));
            c.waitUntil("Blood Camp sees the Watcher", mc -> Mod.field(Mod.ROOT + BC, "watcherEntityId") != null
                    && clientId(mc, "xeyea") >= 0, 200);
            int[] ids = c.onClient(mc -> new int[]{(Integer) Mod.field(Mod.ROOT + BC, "watcherEntityId"), clientId(mc, "xeyea")});
            c.note("Watcher #" + ids[0] + ", eye A #" + ids[1]);
            c.check(ids[1] > ids[0] && ids[1] - ids[0] <= 8, "eye A's id is not just after the Watcher's - the spawned-with-him"
                    + " case was not set up");
            stand(c, AWAY_YAW, 10f);
            taggedMob(c, "zombie", "xeyeb", "[Lv1] Watchful Eye 250❤", -416.5, -416.5);
            c.server().command("tag @e[type=armor_stand,tag=bcdecoy] add bceyetag");
            nextSummonDelay = 2; // the mob one tick before due: both eyes sit on the spot through the landing window
            int[] firstTag = {-1, -1, -1};
            boolean[] drawnEye = {false};
            int[] drawnMob = {0};
            // Each eye 1.5 blocks to a side of the spot, across his line to it: inside the landing search (2 blocks), out of
            // the line of fire (0.3 + 0.6 blocks), so only the tagging decides.
            nextServerStep = tick -> {
                if (tick == 0) {
                    Vec3[] r = c.onClient(mc -> new Vec3[]{endVector(), mc.player.position()});
                    if (r[0] != null) {
                        Vec3 end = r[0];
                        double dx = end.x - r[1].x;
                        double dz = end.z - r[1].z;
                        double len = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
                        double px = -dz / len * 1.5;
                        double pz = dx / len * 1.5;
                        c.server().command(String.format(Locale.ROOT, "tp @e[type=zombie,name=xeyea] %.3f %.3f %.3f",
                                end.x + px, end.y, end.z + pz));
                        c.server().command(String.format(Locale.ROOT, "tp @e[type=zombie,name=xeyeb] %.3f %.3f %.3f",
                                end.x - px, end.y, end.z - pz));
                        c.server().command(String.format(Locale.ROOT, "tp @e[tag=bceyetag] %.3f %.3f %.3f", end.x - px,
                                end.y + 2.2, end.z - pz));
                    }
                }
            };
            long since = c.hx().head();
            Trip t = trip(c, Mob.HURTABLE, true, 20, (tick, mc) -> {
                java.util.Set<Integer> b = bloodIds(mc);
                Map<Integer, Integer> d = drawn(mc);
                int a = clientId(mc, "xeyea");
                int e = clientId(mc, "xeyeb");
                int m = clientId(mc, "blood");
                if (a >= 0 && firstTag[0] < 0 && b.contains(a)) {
                    firstTag[0] = tick;
                }
                if (e >= 0 && firstTag[1] < 0 && b.contains(e)) {
                    firstTag[1] = tick;
                }
                if (m >= 0 && firstTag[2] < 0 && b.contains(m)) {
                    firstTag[2] = tick;
                }
                drawnEye[0] |= (a >= 0 && d.containsKey(a)) || (e >= 0 && d.containsKey(e));
                if (m >= 0 && Integer.valueOf(red).equals(d.get(m))) {
                    drawnMob[0]++;
                }
            });
            long eyeHits = namedAttacks(c, since, "xeyea") + namedAttacks(c, since, "xeyeb");
            long mobHits = namedAttacks(c, since, "blood");
            c.note("tagged at trip tick: eye A " + firstTag[0] + ", eye B " + firstTag[1] + ", mob " + firstTag[2]
                    + "; an eye drawn " + drawnEye[0] + ", mob drawn red on " + drawnMob[0] + " ticks; server attacks: eyes "
                    + eyeHits + ", mob " + mobHits + "; " + fmt(t));
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            c.check(firstTag[0] < 0, "the Watchful Eye spawned with the Watcher was tagged a blood mob at trip tick " + firstTag[0]);
            c.check(firstTag[1] < 0, "the zombie under a Watchful Eye name tag was tagged a blood mob at trip tick " + firstTag[1]);
            c.check(!drawnEye[0], "Blood Mobs ESP drew a Watchful Eye");
            c.check(firstTag[2] >= 0 && drawnMob[0] > 0, "control: the real blood mob was not a highlighted blood mob");
            if (cheat) {
                c.check(eyeHits == 0, "the Trigger Bot hit a Watchful Eye");
                c.check(mobHits >= 1, "control: the Trigger Bot never hit the real blood mob");
            }
        } finally {
            nextServerStep = null;
            nextSummonDelay = null;
            c.server().command("kill @e[tag=bceye]");
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    // ---- bloodcamp2-1102, owner's camp run 3 -----------------------------------------------------------------------

    /** {@link #skullTrip} with the stand's height and skin given. */
    private static boolean skullTripAt(Session c, double x, double y, double z, String texture) {
        String uuid = c.hx().stand(x, y, z, null, "marker", false, "invisible", false, "helmet", head(texture));
        try {
            c.ctx().waitTicks(10);
            for (int i = 0; i < 3; i++) {
                c.hx().call("entity.nudge", "uuid", uuid, "dx", 1.2);
                c.ctx().waitTicks(1);
            }
            for (int i = 0; i < 40; i++) {
                if (c.onClient(mc -> endVector() != null)) {
                    return true;
                }
                c.ctx().waitTicks(1);
            }
            return false;
        } finally {
            c.hx().call("entity.remove", "uuid", uuid);
            c.ctx().waitTicks(5);
        }
    }

    /** A skin no blood mob list has (a made-up texture URL), base64 of the usual "textures" JSON. */
    private static final String UNKNOWN_SKIN = java.util.Base64.getEncoder().encodeToString(
            "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/b1d0dc4a2bcamp2run3unknownskin0000\"}}}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));

    /**
     * Owner's camp, 2026-11-02 run 3 ("it missed a mob being spawned box"). (a) The Watcher left the client's world for six
     * seconds ("Watcher removed by the server") while the first wave's skull flew; every move was dropped and the trip was
     * picked up mid-flight from a position sync, its box 7 blocks off. Here the Watcher's entity is removed, then a skull
     * leaves its case: its trip must be tracked. (b) 8 case stands in his room had skins the known list lacks, and two mobs
     * landed with no trip. A skull with an unknown skin leaving a case spot (y N+0.75) must be tracked; the same skin moving
     * off the case grid (a pet, y N+0.0) must not; a known skin is tracked (control).
     */
    private static void missedBox(Session c) {
        try (HxKit.Settings s = base(c)) {
            String mobTex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "MOB_SKULL_TEXTURES")));
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            boolean known = skullTripAt(c, -421.5, 151.75, -417.5, mobTex);
            boolean unknownCase = skullTripAt(c, -421.5, 151.75, -417.5, UNKNOWN_SKIN);
            boolean unknownOff = skullTripAt(c, -421.3, 151.0, -417.2, UNKNOWN_SKIN);
            // (a) the Watcher gone from the client world (the server removes his entity), then a skull leaves its case
            c.hx().removeStands();
            c.ctx().waitTicks(5);
            boolean gone = c.onClient(mc -> {
                Object id = Mod.field(Mod.ROOT + BC, "watcherEntityId");
                return id == null || mc.level.getEntity((Integer) id) == null;
            });
            boolean whileGone = skullTripAt(c, -421.5, 151.75, -417.5, mobTex);
            c.note("known skin on a case: tracked " + known + "; unknown skin on a case: tracked " + unknownCase
                    + "; unknown skin off the case grid: tracked " + unknownOff + "; Watcher gone from the world " + gone
                    + ", then a known skull leaves its case: tracked " + whileGone);
            c.check(known, "control: a known blood mob skull was not tracked - nothing tested");
            c.check(gone, "the Watcher was still in the client world - the gone case was not set up");
            c.check(whileGone, "a skull that left its case while the Watcher was out of the client world was not tracked"
                    + " (the missed box)");
            c.check(unknownCase, "a skull with a skin not in the blood mob list leaving a display case was not tracked");
            c.check(!unknownOff, "a moving player head off the display-case grid was tracked as a blood mob trip");
        } finally {
            c.hx().removeStands();
        }
    }

    /**
     * Owner's camp, 2026-11-02 run 3: trip #479208 silently took the giant #481603 (tagged by its name tag 120 ticks
     * earlier, standing beside the spot) as its mob, so its own mob, the giant #481789, was never tagged ("aimed at giant
     * #481789 ... which is not tracked as a blood mob") and never clicked. Here a Revoker tagged by its name tag stands 1
     * block from a trip's landing spot from the trip's first tick; the trip's own mob (no name tag) lands a tick before due.
     * The trip's mob must become a blood mob and (cheat) be the one attacked.
     */
    private static void tripSteal(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            nextServerStep = tick -> {
                if (tick == 0) {
                    Vec3[] r = c.onClient(mc -> new Vec3[]{endVector(), mc.player.position()});
                    if (r[0] != null) {
                        double dx = r[0].x - r[1].x;
                        double dz = r[0].z - r[1].z;
                        double len = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
                        taggedHusk(c, "xrevoker3", "Revoker 1.4M❤", r[0].x - dz / len * 1.0, r[0].z + dx / len * 1.0);
                    }
                }
            };
            nextSummonDelay = 2;
            int[] at = {-1, -1};
            long since = c.hx().head();
            Trip t = trip(c, Mob.HURTABLE, true, 25, (tick, mc) -> {
                int rev = clientId(mc, "xrevoker3");
                int mob = clientId(mc, "blood");
                if (rev >= 0 && at[0] < 0 && bloodIds(mc).contains(rev)) {
                    at[0] = tick;
                }
                if (mob >= 0 && at[1] < 0 && bloodIds(mc).contains(mob)) {
                    at[1] = tick;
                }
            });
            c.note("Revoker (name tag) a blood mob at trip tick " + at[0] + ", the trip's own mob at " + at[1] + "; " + fmt(t));
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            c.check(at[0] >= 0, "control: the Revoker under its blood name tag was not a blood mob - nothing tested");
            c.check(at[1] >= 0, "the trip's own mob was never tagged: the trip took the Revoker tagged before it");
            if (cheat) {
                c.check(namedAttacks(c, since, "blood") >= 1, "the Trigger Bot never attacked the trip's mob");
            }
        } finally {
            nextServerStep = null;
            nextSummonDelay = null;
            // Its tagged decoys (xrevoker*, Invulnerable) used to outlive it: one stayed 1 block off the arena's landing
            // spot and every later case's Trigger Bot swung at it (1103p gate: nevermiss-offset "swung 5 time(s) before
            // the mob existed", husk #273 tagged here).
            clearDecoys(c);
        }
    }

    // ---- nevermiss-1102 ---------------------------------------------------------------------------------------------
    // killer560, 2026-11-03: "it shouldn't control it. if never miss is on then it should just attack the tick after it
    // spawns." With Never Miss ON: no Trigger Offset, no kill timer, no landing-spot wait; the Trigger Offset row is
    // hidden. Each case measures the tick: the mod's first click on the mob against the tick Blood Camp tagged it (the
    // first client tick it existed, testkit 1102-bloodcamp-tag-latency), and the server's attack against its summon tick.

    /** The mod's last first click: {mob id, click tick, the tick that mob was tagged}. */
    private static long[] firstClick(Session c) {
        return c.onClient(mc -> (long[]) Mod.staticCall(BC, "lastFirstClickForTest"));
    }

    /**
     * The client game ticks (the clock Blood Camp's {@code now} and its tag tick are read on) on which an attack left the
     * client: the {@code attack} packet on 26.3, {@code interact} on 26.2 (Blood Camp sends no use on a mob). Read on the
     * thread that sent it, so the tick is the one the mod clicked in.
     *
     * <p>Why not the server's clock (nmflake-1103): "the attack reached the server N ticks after the summon" read 19 and 23
     * twice in ~26 runs, both at 12:03:47 on two checkouts at once, both the session's first trip right after the arena
     * fill, while the mod clicked ON its tag tick both times (fc[1] == fc[2]). The test server was behind and catching up
     * (that checkout's log: "Can't keep up! ... 85 ticks behind" at 12:03:40), and a catching-up server runs its ticks back
     * to back, so its tick count between the summon and the attack says nothing about the client. Testkit CLAUDE.md "Load
     * is the normal state" already says it: count client ticks. The server's events still prove the attack was handled.
     */
    private static final class AttackSends implements AutoCloseable {
        final List<Long> ticks = java.util.Collections.synchronizedList(new ArrayList<>());
        private final Session c;
        private final java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> before;

        AttackSends(Session c) {
            this.c = c;
            this.before = c.onClient(mc -> {
                java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> was = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (was != null) {
                        was.accept(p);
                    }
                    String n = p.type().id().getPath();
                    Minecraft m = Minecraft.getInstance();
                    if ((n.equals("attack") || n.equals("interact")) && m.level != null) {
                        ticks.add(m.level.getGameTime());
                    }
                };
                return was;
            });
        }

        /** Whether an attack left on client tick {@code tick}. */
        boolean sentOn(long tick) {
            synchronized (ticks) {
                return ticks.contains(tick);
            }
        }

        @Override
        public void close() {
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = before;
                return null;
            });
        }
    }

    /**
     * Waits until Blood Camp's weapon cooldown since its last click is over, so a mob that appears next is not held by the
     * attack-speed cap (killer560, 2026-10-15: no Blood Camp click sooner after the last than the weapon allows). Returns
     * the ticks waited. nmflake-1103: offspot's no-trip husk was tagged 9 ticks after the trip mob's last click at a
     * 10-tick cooldown and clicked on tick 10 - the cap, not a late Never Miss.
     */
    private static int waitCooldownOver(Session c) {
        for (int i = 0; i < 40; i++) {
            boolean ready = c.onClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Long> clicks = (List<Long>) Mod.staticCall(BC, "recentClickTicks");
                int cd = (Integer) Mod.staticCall(BC, "lastCooldownTicks");
                long now = mc.level.getGameTime();
                return clicks.isEmpty() || now - clicks.get(clicks.size() - 1) >= cd;
            });
            if (ready) {
                return i;
            }
            c.ctx().waitTicks(1);
        }
        return 40;
    }

    // ---- atkspeed-1103 ----------------------------------------------------------------------------------------------
    // killer560, 2026-11-03: "The weapon shouldn't be on cooldown that long I don't think. Have it read attack speed. Most
    // of the time they will be at max attack speed. Don't ignore it but fire it as soon as possible for blood camp."

    private static final String AC = "util.AttackCooldown";

    /** Sets AttackCooldown's remembered tab reading (-1 = none); a jar without the field is left alone. */
    private static void rememberAs(int v) {
        try {
            Mod.setField(AC, "remembered", v);
            // the reading belongs to a connection: without this the first read on a fresh one drops it and takes the cap
            Mod.setField(AC, "rememberedFor", Minecraft.getInstance().getConnection());
        } catch (AssertionError | RuntimeException e) {
            // an older jar: it has no remembered reading
        }
    }

    /** The tab list's Attack Speed line as Hypixel's Stats widget writes it, or (null) no tab and no remembered reading. */
    private static void atkTab(Session c, Integer as) {
        if (as == null) {
            c.hx().tabClear();
            c.ctx().waitTicks(3);
            c.onClient(mc -> {
                rememberAs(-1);
                return null;
            });
            return;
        }
        c.hx().tab(List.of("§r§e§lStats:", "§r Attack Speed: §r§e⚔" + as), null, null);
        int want = Math.min(100, as);
        c.waitUntil("the tab's Attack Speed " + as + " is read", mc -> {
            Object v = Mod.staticCall(AC, "attackSpeed", mc);
            return v instanceof Integer i && i == want;
        }, 60);
    }

    /** Hypixel's tab line forms against AttackCooldown.parseTabLine, and where the stat comes from when none is shown. */
    private static void atkSpeedParse(Session c) {
        Object[][] lines = {
                {" Attack Speed: §e⚔45", 45}, {"Attack Speed: 82", 82}, {"Attack Speed: 100", 100},
                {" Attack Speed: ⚔150", 100}, {"Attack Speed: ⚔45.5", 45}, {"Attack Speed: ⚔0", 0},
                {" Attack Speed: ⚔12 (+3)", 12},
                {"Bonus Attack Speed: +10%", -1}, {" Speed: ✦400", -1}, {"[VIP] Bob: Attack Speed: 100", -1},
                {"Attack Speed: ⚔1234", -1}, {"Attack Speed:", -1}};
        List<String> wrong = new ArrayList<>();
        for (Object[] l : lines) {
            int got = c.onClient(mc -> (Integer) Mod.staticCall(AC, "parseTabLine", l[0]));
            if (got != (Integer) l[1]) {
                wrong.add("'" + l[0] + "' read " + got + ", want " + l[1]);
            }
        }
        c.note("tab line forms: " + lines.length + " checked, wrong " + wrong);
        c.check(wrong.isEmpty(), "Attack Speed tab lines misread: " + wrong);
        // round(10 / (1 + AS/100)): 0 -> 10, 45 -> 7, 82 -> 5, 100 -> 5; a shortbow ceil: 82 -> 6.
        int[][] ticks = {{0, 0, 10}, {45, 0, 7}, {82, 0, 5}, {100, 0, 5}, {82, 1, 6}, {100, 1, 5}};
        for (int[] t : ticks) {
            int got = c.onClient(mc -> (Integer) Mod.staticCall(AC, "hypixelTicks", t[0], t[1] == 1));
            c.check(got == t[2], "hypixelTicks(" + t[0] + ", shortbow " + (t[1] == 1) + ") = " + got + ", want " + t[2]);
        }
        try {
            // From the live tab, then remembered when the tab stops showing it, then the cap once nothing was ever seen.
            atkTab(c, 45);
            String[] src = new String[3];
            int[] as = new int[3];
            src[0] = c.onClient(mc -> (String) Mod.staticCall(AC, "attackSpeedSource"));
            c.hx().tabClear();
            c.ctx().waitTicks(5);
            as[1] = c.onClient(mc -> (Integer) Mod.staticCall(AC, "attackSpeed", mc));
            src[1] = c.onClient(mc -> (String) Mod.staticCall(AC, "attackSpeedSource"));
            c.onClient(mc -> {
                rememberAs(-1);
                return null;
            });
            as[2] = c.onClient(mc -> (Integer) Mod.staticCall(AC, "attackSpeed", mc));
            src[2] = c.onClient(mc -> (String) Mod.staticCall(AC, "attackSpeedSource"));
            int cdUnknown = c.onClient(mc -> (Integer) Mod.staticCall(AC, "intervalTicks", mc));
            c.note("tab 45: source '" + src[0] + "'; tab cleared: " + as[1] + " from '" + src[1] + "'; never seen: " + as[2]
                    + " from '" + src[2] + "', " + cdUnknown + " ticks between hits");
            c.check(src[0].equals("tab list"), "the tab's Attack Speed was not read from the tab list: " + src[0]);
            c.check(as[1] == 45 && src[1].equals("last tab reading"), "the last tab reading was not kept: " + as[1] + " from "
                    + src[1]);
            c.check(as[2] == 100 && cdUnknown == 5, "an Attack Speed never shown read " + as[2] + " (" + cdUnknown
                    + " ticks), want the cap: 100, 5 ticks");
        } finally {
            atkTab(c, null);
        }
    }

    /**
     * The owner's ask on the clock: a blood mob that appears 5-9 ticks after Blood Camp's last click (inside the old flat
     * 10-tick cooldown) is clicked on its tag tick when he is at the cap (the tab says 100, or it says nothing), and only
     * at the 10th tick when the tab says 0 - the cap still holds, it is just read right. For Never Miss and the plain Trigger
     * Bot's next-mob pass alike. No trip: two name-tagged husks, the second summoned under his look once the first is hit.
     */
    private static void atkSpeedNext(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            if (!cheat) {
                c.skipLegit("legit jar: no Trigger Bot; the stat itself is 1103-bloodcamp-atkspeed-parse");
                return;
            }
            s.with(BC_CFG, "TriggerBotEnabled", true);
            stand(c, 0f, 0f);
            Object[][] trials = {{true, null, 5}, {true, 100, 5}, {true, 0, 10}, {false, null, 5}, {false, 0, 10}};
            int n = 0;
            for (Object[] tr : trials) {
                boolean nm = (Boolean) tr[0];
                Integer as = (Integer) tr[1];
                int cd = (Integer) tr[2];
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(BC_CFG), "setNeverMiss", nm);
                    return null;
                });
                atkTab(c, as);
                if (as == null) {
                    c.onClient(mc -> {
                        rememberAs(-1);
                        return null;
                    });
                }
                String first = "atkA" + n;
                String second = "atkB" + n;
                n++;
                double[] a = {-421.0, -417.5};
                double[] b = {-418.5, -417.0};
                aimAt(c, a);
                waitCooldownOver(c);
                long[] fc0 = firstClick(c);
                taggedNoTrip(c, first, a);
                c.waitUntil("the first mob " + first + " is clicked", mc -> {
                    long[] f = (long[]) Mod.staticCall(BC, "lastFirstClickForTest");
                    return f[1] != fc0[1] && f[0] == clientId(mc, first);
                }, 40);
                long prev0 = firstClick(c)[1];
                aimAt(c, b);
                // summon once 5 ticks have passed: its tag lands 6-8 ticks after the last click (inside the old 10), so at the cap
                // it is clicked on its tag tick, and at 0 Attack Speed only at +10
                c.waitUntil("5 ticks since the first click", mc -> mc.level.getGameTime() - prev0 >= 5, 20);
                long[] fc1 = firstClick(c);
                taggedNoTrip(c, second, b);
                c.waitUntil("the second mob " + second + " is clicked", mc -> {
                    long[] f = (long[]) Mod.staticCall(BC, "lastFirstClickForTest");
                    return f[1] != fc1[1] && f[0] == clientId(mc, second);
                }, 40);
                long[] fc = firstClick(c);
                int read = c.onClient(mc -> (Integer) Mod.staticCall(BC, "lastCooldownTicks"));
                // the cap counts from Blood Camp's last click before this one (the first mob's, or a re-click of it)
                List<Long> all = clientTicks(c, "recentClickTicks");
                long prev = prev0;
                long before = prev;
                for (long t : all) {
                    if (t < fc[1] && t > before) {
                        before = t;
                    }
                }
                if (before != prev) {
                    c.note("the first mob was clicked again at " + before + " before the second mob's click");
                    prev = before;
                }
                long tagGap = fc[2] - prev;
                long clickGap = fc[1] - prev;
                long want = Math.max(fc[2], prev + cd);
                c.note(String.format(Locale.ROOT, "Never Miss %s, tab Attack Speed %s: cooldown %d ticks; first mob clicked at %d,"
                        + " second tagged +%d, clicked +%d (want tick %d)", nm ? "ON" : "OFF", as == null ? "not shown" : as,
                        read, prev, tagGap, clickGap, want));
                String what = "Never Miss " + (nm ? "ON" : "OFF") + ", Attack Speed " + (as == null ? "not shown" : as);
                c.check(read == cd, what + ": the cooldown read " + read + " ticks, want " + cd);
                c.check(tagGap < 10, what + ": the second mob was tagged " + tagGap + " ticks after the click, not inside the"
                        + " old 10-tick window - nothing was tested");
                c.check(fc[1] == want, what + ": the second mob was clicked " + clickGap + " ticks after the first click,"
                        + " tagged at +" + tagGap + " - want the first tick the " + cd + "-tick cooldown allows (+"
                        + (want - prev) + ")");
                c.server().command("kill @e[tag=bcdecoy]");
                c.ctx().waitTicks(3);
            }
        } finally {
            clearDecoys(c);
            atkTab(c, null);
            c.hx().removeStands();
        }
    }

    private static void aimAt(Session c, double[] at) {
        c.onClient(mc -> {
            float[] l = look(mc, new Vec3(at[0], 152.4, at[1]));
            mc.player.setYRot(l[0]);
            mc.player.setXRot(l[1]);
            return null;
        });
        c.ctx().waitTicks(2);
    }

    /** A husk named {@code name} under a blood name tag (the room scan tags it), at {@code at}. */
    private static void taggedNoTrip(Session c, String name, double[] at) {
        c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,NoGravity:1b,"
                + "Silent:1b,PersistenceRequired:1b,Health:20f,CustomName:\"%s\"}", at[0], at[1], name));
        c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],Invisible:1b,"
                + "NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}", at[0], at[1]));
    }

    private static void setNeverMiss(Session c, boolean on, int offset) {
        c.onClient(mc -> {
            Mod.call(Mod.cfg(BC_CFG), "setNeverMiss", on);
            Mod.call(Mod.cfg(BC_CFG), "setTriggerOffsetTicks", offset);
            return null;
        });
    }

    /** Never Miss ON at Trigger Offset -5, 0 and +5: the same attack tick every time, never before the mob; OFF: shifted. */
    private static void neverMissOffset(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            watcher(c, WATCHER_IN);
            if (!cheat) {
                stand(c, 0f, 0f);
                Trip t = trip(c, Mob.HURTABLE, true, 20, null);
                c.check(t.tracked, "legit: the trip was never tracked");
                c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                return;
            }
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            for (int off : new int[]{-5, 0, 5}) {
                setNeverMiss(c, true, off);
                stand(c, 0f, 0f);
                long[] before0 = firstClick(c);
                nextSummonDelay = 3; // the mob appears on its due tick
                Trip t;
                boolean sent;
                try (AttackSends sends = new AttackSends(c)) {
                    t = trip(c, Mob.HURTABLE, true, 20, null);
                    sent = sends.sentOn(firstClick(c)[1]);
                }
                long summon = lastSummonTick;
                int before = lastClicksBeforeSummon;
                long[] fc = firstClick(c);
                long lag = t.serverAttacks.isEmpty() ? -1 : t.serverAttacks.get(0) - summon;
                c.note(String.format(Locale.ROOT, "Never Miss ON, offset %+d: %s; clicks before the mob %d; summoned at server"
                        + " tick %d, first attack +%d server ticks (not judged: the server's clock under load); mod first click"
                        + " at client tick %d on #%d, tagged at %d, attack packet sent that tick %s", off, fmt(t), before,
                        summon, lag, fc[1], fc[0], fc[2], sent));
                c.check(t.tracked, "offset " + off + ": the trip was never tracked - nothing was tested");
                c.check(before == 0, "Never Miss, offset " + off + ": swung " + before + " time(s) before the mob existed");
                c.check(t.attacks >= 1 && !t.serverAttacks.isEmpty(), "Never Miss, offset " + off + ": never attacked (no"
                        + " attack handled by the server)");
                // The owner's measure, on the client's own clock: the click on the mob's tag tick (the first client tick it
                // existed, 1102-bloodcamp-tag-latency), whatever the offset - so the offset never moves it.
                c.check(fc[1] != before0[1] && fc[2] >= 0 && fc[1] == fc[2], "Never Miss, offset " + off + ": the first click"
                        + " went at tick " + fc[1] + ", the mob was tagged at " + fc[2] + " - want the same tick (the first tick"
                        + " after it spawned)");
                c.check(sent, "Never Miss, offset " + off + ": no attack packet left the client on its click tick " + fc[1]);
            }
            // Control: Never Miss OFF, the offset still moves the first click. Judged on the click's own countdown
            // reading: the kill timer itself (ping in ticks) can read a tick apart between two trips (-0.2 / -1.2 seen on
            // 2026-11-02), which is not the offset.
            double[] at = new double[2];
            int[] beforeOff = new int[2];
            int k = 0;
            for (int off : new int[]{-5, 5}) {
                setNeverMiss(c, false, off);
                stand(c, 0f, 0f);
                nextSummonDelay = 3;
                Trip t = trip(c, Mob.HURTABLE, true, 20, null);
                at[k] = t.triggerAt;
                beforeOff[k] = lastClicksBeforeSummon;
                c.note(String.format(Locale.ROOT, "Never Miss OFF, offset %+d: %s; clicks before the mob %d; first click %.1f"
                        + " ticks after the kill timer", off, fmt(t), lastClicksBeforeSummon, t.killAt - t.triggerAt));
                c.check(!Double.isNaN(t.triggerAt), "Never Miss OFF, offset " + off + ": no click - nothing was tested");
                k++;
            }
            c.check(Math.abs((at[0] - at[1]) - 10.0) < 1.01, String.format(Locale.ROOT, "Never Miss OFF: offsets -5 and +5"
                    + " clicked at %.1f and %.1f ticks left, want 10 apart (the offset still applies)", at[0], at[1]));
            c.check(beforeOff[0] >= 1, "Never Miss OFF, offset -5: the early click did not go before the mob appeared");
        } finally {
            nextSummonDelay = null;
            c.hx().removeStands();
        }
    }

    /** The Kill Popup's kill timer far away (closed): Never Miss attacks anyway; OFF holds every click. */
    /**
     * killer560, 2026-11-04: "blood camp triggerbot still kills before the kill alert goes off". His 00:25:01 camp: Never
     * Miss clicked a floor giant and a player-model mob 11 and 4 ticks before the gate opened, as he walked in. Never Miss
     * ON with the kill timer closed must not click; once KILL is up it hits the mob on its tag tick. OFF is the control.
     */
    private static void neverMissKillTimer(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            greet(c);
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 3000 + lead);
                return null;
            });
            c.ctx().waitTicks(2);
            boolean timerOpen = c.onClient(mc -> (Boolean) Mod.staticCall(BC_MT, "killTimerAllowsForTest", 0));
            c.check(!timerOpen, "the kill timer was open with KILL 3000 ticks away - nothing was tested");
            if (!cheat) {
                Trip t = trip(c, Mob.HURTABLE, true, 20, null);
                c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                return;
            }
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            setNeverMiss(c, true, 5);
            stand(c, 0f, 0f);
            nextSummonDelay = 3;
            Trip closed = trip(c, Mob.HURTABLE, true, 20, null);
            boolean openClosed = c.onClient(mc -> (Boolean) Mod.staticCall(BC, "lastAttackOpen"));
            c.note("kill timer closed, Never Miss ON: " + fmt(closed) + "; attack gate open " + openClosed);
            c.check(closed.tracked, "the trip was never tracked - nothing was tested");
            c.check(!openClosed && closed.clicks == 0 && closed.serverAttacks.isEmpty(), "Never Miss clicked "
                    + closed.clicks + " time(s) (server attacks " + closed.serverAttacks + ") before the Kill Popup's KILL");
            // KILL is up: Never Miss hits the mob on its tag tick.
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + lead - 5);
                return null;
            });
            c.ctx().waitTicks(2);
            boolean nowOpen = c.onClient(mc -> (Boolean) Mod.staticCall(BC_MT, "killTimerAllowsForTest", 0));
            c.check(nowOpen, "the kill timer did not open with KILL 5 ticks ago - nothing was tested");
            stand(c, 0f, 0f);
            nextSummonDelay = 3;
            long[] before0 = firstClick(c);
            Trip on;
            boolean sent;
            try (AttackSends sends = new AttackSends(c)) {
                on = trip(c, Mob.HURTABLE, true, 20, null);
                sent = sends.sentOn(firstClick(c)[1]);
            }
            boolean open = c.onClient(mc -> (Boolean) Mod.staticCall(BC, "lastAttackOpen"));
            long[] fc = firstClick(c);
            c.note("kill timer open, Never Miss ON: " + fmt(on) + "; attack gate open " + open + "; first click tick "
                    + fc[1] + ", tagged " + fc[2] + ", attack packet sent that tick " + sent);
            c.check(open, "Never Miss: the attack gate stayed closed after KILL");
            c.check(on.attacks >= 1 && !on.serverAttacks.isEmpty(), "Never Miss: no attack handled after KILL");
            c.check(fc[1] != before0[1] && fc[2] >= 0 && fc[1] == fc[2], "Never Miss: the first click (tick " + fc[1]
                    + ") was not on the mob's tag tick " + fc[2]);
            c.check(sent, "Never Miss: no attack packet left the client on its click tick " + fc[1]);
        } finally {
            nextSummonDelay = null;
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-04: "it will time mobs alive from the tick the kill timer goes off. it should wait till the mob
     * after that spawns to count any alive mobs". Two blood mobs stand on the floor through the kill timer: Mob Ticks must
     * stay 0 until a trip's mob lands after KILL, then count while mobs are alive.
     */
    private static void statsSpawn(Session c) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobTicks", true).with(BC_CFG, "HudMobsLeft", true).with(BC_CFG, "PartyMessage", false);
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            taggedHusk(c, "stat1", "Revoker 1M❤", -421.0, -417.5);
            taggedHusk(c, "stat2", "Revoker 1M❤", -417.5, -421.0);
            greet(c);
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 10 + lead);
                return null;
            });
            c.waitUntil("the kill timer goes off", mc -> !"WAITING_KILL".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
            c.ctx().waitTicks(20);
            Object[] r = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "ticksLost"),
                    Mod.staticCall(BC_STATS, "phaseName"), Mod.staticCall(BC_STATS, "aliveForTest")});
            long waiting = (Long) r[0];
            c.note("20 ticks after the kill timer with " + r[2] + " old blood mob(s) alive and no new spawn: Mob Ticks "
                    + waiting + ", phase " + r[1]);
            c.check(Integer.valueOf(2).equals(r[2]), "the two floor mobs were not counted alive (" + r[2]
                    + ") - nothing was tested");
            c.check(waiting == 0, "Mob Ticks counted " + waiting + " ticks from the kill timer with no mob spawned since");
            c.check("WAITING_SPAWN".equals(r[1]), "phase " + r[1] + " after the kill timer, want WAITING_SPAWN");
            Trip t = trip(c, Mob.HURTABLE, true, 20, null);
            Object[] after = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "ticksLost"),
                    Mod.staticCall(BC_STATS, "phaseName")});
            c.ctx().waitTicks(20);
            long later = c.onClient(mc -> (Long) Mod.staticCall(BC_STATS, "ticksLost"));
            c.note("after a trip's mob landed (" + fmt(t) + "): phase " + after[1] + ", Mob Ticks " + after[0] + ", 20 client ticks"
                    + " later " + later);
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            c.check("ALIVE".equals(after[1]), "the first mob since the kill timer did not start the count (phase "
                    + after[1] + ")");
            c.check((Long) after[0] > 0 && later - (Long) after[0] >= 8, "with blood mobs alive after the new spawn Mob"
                    + " Ticks went " + after[0] + " -> " + later + " in 20 client ticks (it counts server ticks)");
        } finally {
            clearDecoys(c);
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /**
     * bloodlost-1109 (killer560: the time-lost figure "not working if i am far away nor not in blood room or mage myself"):
     * with the Watcher and every blood mob out of the client world (entity range) the greeting and KILL still arrive, but
     * nothing can be seen, and the old figure was a flat 0. It must read unknown (no party message), or "at least N" when a
     * count had started in view and the mobs then left it.
     */
    private static void statsFar(Session c, boolean partial) {
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "HudMobTicks", true).with(BC_CFG, "PartyMessage", false);
            clearDecoys(c);
            c.hx().removeStands();
            greet(c);
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 10 + lead);
                return null;
            });
            c.waitUntil("the kill timer goes off", mc -> "WAITING_SPAWN".equals(Mod.staticCall(BC_STATS, "phaseName")), 60);
            if (partial) {
                c.onClient(mc -> Mod.staticCall(BC_STATS, "tripMobLandedForTest", -1));
            }
            c.ctx().waitTicks(30);
            Object[] r = c.onClient(mc -> new Object[]{Mod.staticCall(BC_STATS, "lostUnknown"),
                    Mod.staticCall(BC_STATS, "blindTicks"), Mod.staticCall(BC_STATS, "ticksLost"),
                    Mod.staticCall(BC_STATS, "hudLinesForTest")});
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            c.ctx().waitTicks(3);
            String msg = c.onClient(mc -> (String) Mod.staticCall(BC_STATS, "lastMessage"));
            c.note("far, partial=" + partial + ": unknown " + r[0] + ", blind ticks " + r[1] + ", counted " + r[2] + ", HUD "
                    + r[3] + ", message \"" + msg + "\"");
            if (partial) {
                c.check(Boolean.FALSE.equals(r[0]) && (Long) r[1] >= 8, "a count started in view and the mobs left it: unknown "
                        + r[0] + ", blind ticks " + r[1] + ", want a lower bound");
                c.check(msg != null && msg.contains("at least"), "the summary did not say \"at least\": " + msg);
            } else {
                c.check(Boolean.TRUE.equals(r[0]), "never in view for 30 ticks and the figure is not unknown (" + r[0] + ", "
                        + r[2] + ")");
                c.check(msg != null && msg.contains("unknown") && !msg.contains("0 ticks"), "the summary quotes a number: " + msg);
            }
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
        }
    }

    /** BloodCampMoveTimer's private {@code moveAtElapsed}. */
    private static long moveAtElapsed() {
        try {
            java.lang.reflect.Field f = Mod.cls(BC_MT).getDeclaredField("moveAtElapsed");
            f.setAccessible(true);
            return f.getLong(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read moveAtElapsed", e);
        }
    }

    /** Runs the ping clock {@code n} ticks ahead of the server's game time; returns how far it actually moved. */
    private static long clockAhead(Session c, int n) {
        return c.onClient(mc -> {
            // tickForTest advances an untrusted clock by one; a trusted one ignores it, pingForTest advances that one.
            long before = (Long) Mod.staticCall("util.PerTickServerClock", "now");
            boolean trusted = (Boolean) Mod.staticCall("util.PerTickServerClock", "trusted");
            for (int i = 0; i < n; i++) {
                Mod.staticCall("util.PerTickServerClock", trusted ? "pingForTest" : "tickForTest");
            }
            return (Long) Mod.staticCall("util.PerTickServerClock", "now") - before;
        });
    }

    /**
     * killer560, 2026-11-04: "some watchers the kill still comes up way too late. its normally the really fast watchers".
     * In his Blood Rooms Hypixel sent 20-24 pings per 20 ticks, so the ping clock ran up to a quarter ahead of game time:
     * a 14 s last wave read 16-18 s, took the old long-gap table (24 s), and put KILL 60 ticks after the move; the same
     * overcount opened the gate early elsewhere. The move time is the floor's whatever the gap, and KILL counts on the
     * lesser of the ping clock and game time.
     */
    private static void gameTimeKill(Session c) {
        try (HxKit.Settings s = base(c)) {
            watcher(c, WATCHER_IN);
            stand(c, 0f, 0f);
            c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
            c.ctx().waitTicks(5);
            long ahead = clockAhead(c, 400);
            c.check(ahead >= 380, "the ping clock moved only " + ahead + " ticks - nothing was tested");
            c.hx().chat("[BOSS] The Watcher: Let's see how you can handle this.");
            c.ctx().waitTicks(5);
            Object[] r = c.onClient(mc -> new Object[]{moveAtElapsed(),
                    Mod.staticCall(BC_MT, "fastWatcherMoveTicksForTest",
                            Mod.staticCall("secrets.DungeonState", "getFloor")),
                    Mod.staticCall(BC_MT, "elapsedSinceGreeting")});
            c.note("last wave 5 game ticks after the greeting with the ping clock " + ahead + " ahead: move at " + r[0]
                    + ", floor time " + r[1] + ", elapsed " + r[2]);
            c.check(String.valueOf(r[1]).equals(String.valueOf(r[0])), "a last wave read as " + (ahead + 5) / 20.0
                    + " s on the ping clock moved the Watcher at " + r[0] + " ticks, want the floor's " + r[1]);
            c.check(((Number) r[2]).longValue() < 60, "elapsed since the greeting reads " + r[2]
                    + " ticks, 10 game ticks after it");
            // KILL 40 game ticks away; the ping clock runs 100 more ahead.
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
                int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
                Mod.setField(BC_MT, "moveAtElapsed", elapsed + 40 + lead);
                return null;
            });
            long more = clockAhead(c, 100);
            boolean early = c.onClient(mc -> (Boolean) Mod.staticCall(BC_MT, "killTimerAllowsForTest", 0));
            c.note("KILL 40 game ticks away, ping clock " + more + " more ahead: open " + early);
            c.check(more >= 90, "the ping clock moved only " + more + " ticks - nothing was tested");
            c.check(!early, "the kill timer opened 40 game ticks early with the ping clock ahead");
            c.waitUntil("KILL comes up on game time", mc -> (Boolean) Mod.staticCall(BC_MT, "killTimerAllowsForTest", 0), 80);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /** A mob 1.5 blocks off its trip's landing spot, and a blood mob with no trip at all: both hit the tick after spawn. */
    private static void neverMissOffSpot(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            watcher(c, WATCHER_IN);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
                setNeverMiss(c, true, 5);
            }
            stand(c, 0f, 0f);
            long since = c.hx().head();
            nextSummonDelay = 3;
            nextSummonDx = 1.5;
            long[] fcA = firstClick(c);
            Trip t;
            boolean sent;
            try (AttackSends sends = new AttackSends(c)) {
                t = trip(c, Mob.HURTABLE, true, 20, null);
                sent = sends.sentOn(firstClick(c)[1]);
            }
            long summon = lastSummonTick;
            int before = lastClicksBeforeSummon;
            long[] fc = firstClick(c);
            long lag = t.serverAttacks.isEmpty() ? -1 : t.serverAttacks.get(0) - summon;
            long onIt = namedAttacks(c, since, "blood");
            c.note("mob 1.5 blocks off the landing spot: " + fmt(t) + "; clicks before it " + before + "; attacks on it "
                    + onIt + ", first +" + lag + " server ticks after the summon (not judged, see AttackSends); first click"
                    + " tick " + fc[1] + ", tagged " + fc[2] + ", attack packet sent that tick " + sent);
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            if (!cheat) {
                c.check(t.clicks == 0 && t.serverAttacks.isEmpty(), "legit jar: the Trigger Bot clicked");
                return;
            }
            c.check(before == 0, "Never Miss swung " + before + " time(s) before the off-spot mob existed");
            c.check(onIt >= 1, "the mob off its landing spot was never attacked (no attack on it handled by the server)");
            c.check(fc[1] != fcA[1] && fc[1] == fc[2] && fc[2] >= 0, "off-spot: first click tick " + fc[1] + ", tagged "
                    + fc[2] + " - want the same tick");
            c.check(sent, "off-spot: no attack packet left the client on its click tick " + fc[1]);

            // No trip at all: a blood mob (name tag) appears under his look.
            double x = -421.0;
            double z = -417.5;
            c.onClient(mc -> {
                float[] l = look(mc, new Vec3(x, 152.4, z));
                mc.player.setYRot(l[0]);
                mc.player.setXRot(l[1]);
                return null;
            });
            c.ctx().waitTicks(3);
            // The first mob's last click must be a weapon cooldown back, or the attack-speed cap (an owner rule) holds the
            // no-trip mob's first click and the case reads the cap as a late Never Miss (nmflake-1103).
            int waited = waitCooldownOver(c);
            long since2 = c.hx().head();
            long[] fc0 = firstClick(c);
            long[] fc2;
            boolean sent2;
            long summon2;
            try (AttackSends sends = new AttackSends(c)) {
                c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,"
                        + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Health:20f,CustomName:\"loner\"}", x, z));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],"
                        + "Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}", x, z));
                summon2 = c.hx().call("server.tick").getAsLong();
                c.ctx().waitTicks(15);
                fc2 = firstClick(c);
                sent2 = sends.sentOn(fc2[1]);
            }
            int id = c.onClient(mc -> clientId(mc, "loner"));
            List<Long> at = new ArrayList<>();
            for (JsonObject e : c.hx().events(since2, "attack_entity")) {
                if (e.has("name") && e.get("name").getAsString().equals("loner")) {
                    at.add(e.get("tick").getAsLong());
                }
            }
            long lag2 = at.isEmpty() ? -1 : at.get(0) - summon2;
            c.note("blood mob with no trip (summoned after " + waited + " tick(s) waiting out the weapon cooldown): client #"
                    + id + ", server attacks " + at + " (summoned at " + summon2 + ", first +" + lag2 + ", not judged); first"
                    + " click on #" + fc2[0] + " tick " + fc2[1] + ", tagged " + fc2[2] + ", attack packet sent that tick "
                    + sent2);
            c.check(id >= 0, "the no-trip husk never reached the client - nothing was tested");
            c.check(waited < 40, "the weapon cooldown never ran out before the no-trip mob - nothing was tested");
            c.check(fc2[1] != fc0[1] && fc2[0] == id, "the blood mob with no trip was never clicked");
            c.check(fc2[1] == fc2[2], "no trip: first click tick " + fc2[1] + ", tagged " + fc2[2] + " - want the same tick");
            c.check(sent2, "no trip: no attack packet left the client on its click tick " + fc2[1]);
            c.check(!at.isEmpty(), "no trip: the server handled no attack on the mob");
        } finally {
            nextSummonDelay = null;
            nextSummonDx = null;
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    /**
     * Owner's camp, 2026-11-02 run 3: "it killed the first few but not all of them it left one". Player #481791 was hit at
     * 2107 and then held "already hit" while he looked at it for 121 ticks. Here a trip's mob takes 20 hits (an empty hand
     * does 1): the Trigger Bot hits it, it survives, and it must be clicked again at the weapon's pace (10 ticks apart at 0
     * Attack Speed) while it lives - never faster.
     */
    private static void hitAlive(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true);
            }
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:air");
            stand(c, 0f, 0f);
            Trip t = trip(c, Mob.HURTABLE, true, 70, null);
            List<Long> g = gaps(t.serverAttacks);
            c.note("a mob that survives the first hit: " + fmt(t) + ", attack gaps " + g);
            c.check(t.tracked, "the trip was never tracked - nothing was tested");
            if (!cheat) {
                c.check(t.serverAttacks.isEmpty(), "legit jar: something attacked");
                return;
            }
            c.check(!t.serverAttacks.isEmpty(), "control: the Trigger Bot never hit the mob - nothing tested");
            c.check(t.serverAttacks.size() >= 3, "the mob survived its first hit and was attacked only "
                    + t.serverAttacks.size() + " time(s) in 70 ticks (the mob left alive)");
            c.check(g.stream().allMatch(x -> x >= 10), "attacks came faster than the weapon allows (10 ticks): " + g);
        } finally {
            c.hx().removeStands();
        }
    }

    /**
     * Owner's camp 3 (2026-11-02 20:25:04): player #481791 was hit once, survived, and was left "already hit" for six
     * seconds while he looked at it. With Never Miss ON a hit blood mob that is still alive is hit again at the weapon's
     * pace; OFF, since bloodcamp2-1102 (the same camp-3 complaint), clicks it again too, once its hurt flash is over
     * (BloodCampFeature.hitButAlive) - so OFF must re-click as well, and ON must never be slower than OFF.
     */
    private static void neverMissRehit(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            watcher(c, WATCHER_IN);
            if (cheat) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            }
            long[] counts = new long[2];
            int[] cooldown = {0};
            for (int pass = 0; pass < (cheat ? 2 : 1); pass++) {
                boolean on = pass == 0;
                if (cheat) {
                    setNeverMiss(c, on, 1);
                }
                stand(c, 0f, 0f);
                double x = -421.0;
                double z = -417.5;
                String name = on ? "rehit" : "rehitoff";
                c.onClient(mc -> {
                    float[] l = look(mc, new Vec3(x, 152.4, z));
                    mc.player.setYRot(l[0]);
                    mc.player.setXRot(l[1]);
                    return null;
                });
                long since = c.hx().head();
                c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,"
                        + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Health:20f,CustomName:\"%s\"}", x, z, name));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],"
                        + "Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}", x, z));
                c.ctx().waitTicks(40);
                boolean hit = c.onClient(mc -> {
                    int id = clientId(mc, name);
                    return id >= 0 && mc.level.getEntity(id) instanceof net.minecraft.world.entity.LivingEntity le
                            && le.getHealth() < le.getMaxHealth();
                });
                counts[pass] = namedAttacks(c, since, name);
                cooldown[0] = c.onClient(mc -> (Integer) Mod.staticCall(BC, "lastCooldownTicks"));
                c.note("Never Miss " + (on ? "ON" : "OFF") + ": " + counts[pass] + " attacks on a live blood mob in 40 ticks,"
                        + " hurt " + hit + ", weapon cooldown " + cooldown[0] + " ticks");
                clearDecoys(c);
                if (!cheat) {
                    c.check(counts[0] == 0, "legit jar: something attacked");
                    return;
                }
                c.check(hit, (on ? "ON" : "OFF") + ": the mob was never hurt - nothing was tested");
            }
            long want = Math.max(2, 40 / Math.max(1, cooldown[0]) - 1);
            c.check(counts[0] >= want, "Never Miss ON: a hit blood mob still alive was attacked only " + counts[0]
                    + " time(s) in 40 ticks, want at least " + want + " (hit again at the weapon's pace, " + cooldown[0]
                    + " ticks)");
            c.check(counts[1] >= 2, "Never Miss OFF: a hit blood mob still alive was clicked only " + counts[1]
                    + " time(s) in 40 ticks, want it clicked again once its hurt flash is over (bloodcamp2-1102)");
            c.check(counts[0] >= counts[1], "Never Miss ON hit the live mob fewer times (" + counts[0] + ") than OFF ("
                    + counts[1] + ")");
        } finally {
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    /**
     * killer560, 2026-11-25: "our camp should be 2 ticking on the cant miss setting but it is sometimes doing more than 1
     * tick." In his 55 F7 camps the Trigger Bot clicked 98% of free mobs on the tick they appeared and most died 1-2 ticks
     * past the round trip; the slow ones that were the mod's own were the clicks that showed no hit: the retry waited a round
     * trip + 4 ticks (7 at 80 ms) where his weapon allowed 5. With Never Miss ON, Attack Speed 100 (5-tick cooldown) and
     * +50, +100 and +150 ms on the wire: a blood mob that dies to one hit is clicked the tick it is tagged with the attack
     * sent that tick, and one that takes no damage (every click a miss) is clicked again at max(cooldown, round trip + 2)
     * ticks, never later (one tick of slack for the server's clock).
     */
    private static void neverMissPing(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Trigger Bot");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", true);
            setNeverMiss(c, true, 1);
            stand(c, 0f, 0f);
            atkTab(c, 100);
            double[] at = {-421.0, -417.5};
            int n = 0;
            for (int lag : new int[]{50, 100, 150}) {
                c.onClient(mc -> {
                    dev.testkit.harness.Latency.install(lag);
                    return null;
                });
                c.waitUntil("the automation ping follows +" + lag + " ms",
                        mc -> (Integer) Mod.staticCall("util.PingTracker", "automationMs") >= lag * 9 / 10, 600);
                int ping = c.onClient(mc -> (Integer) Mod.staticCall("util.PingTracker", "automationMs"));
                int rtt = (int) Math.ceil(ping / 50.0);
                // A mob that dies to one hit.
                aimAt(c, at);
                waitCooldownOver(c);
                String one = "nmp1x" + n;
                long[] fc0 = firstClick(c);
                long[] fc;
                boolean sent;
                long since = c.hx().head();
                try (AttackSends sends = new AttackSends(c)) {
                    c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,"
                            + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Health:1f,CustomName:\"%s\"}", at[0], at[1], one));
                    c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],"
                            + "Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}", at[0], at[1]));
                    c.ctx().waitTicks(15 + 2 * rtt);
                    fc = firstClick(c);
                    sent = sends.sentOn(fc[1]);
                }
                long hits = namedAttacks(c, since, one);
                c.note("+" + lag + " ms (automation ping " + ping + "): one-hit mob first click tick " + fc[1] + ", tagged "
                        + fc[2] + ", attack sent that tick " + sent + ", server attacks " + hits);
                c.check(fc[1] != fc0[1] && hits >= 1, "+" + lag + " ms: the one-hit blood mob was never clicked");
                c.check(fc[1] == fc[2], "+" + lag + " ms: first click tick " + fc[1] + ", tagged " + fc[2]
                        + " - want the tick it was tagged");
                c.check(sent, "+" + lag + " ms: no attack packet left the client on its click tick " + fc[1]);
                clearDecoys(c);
                // A mob that takes no damage: every click is a miss, retried at the weapon's pace.
                waitCooldownOver(c);
                String miss = "nmp2x" + n;
                long since2 = c.hx().head();
                c.server().command(String.format(Locale.ROOT, "summon husk %.2f 151 %.2f {Tags:[\"bcdecoy\"],NoAI:1b,"
                        + "NoGravity:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b,Health:20f,CustomName:\"%s\"}",
                        at[0], at[1], miss));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f 152.2 %.2f {Tags:[\"bcdecoy\"],"
                        + "Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Revoker 1M❤\"}", at[0], at[1]));
                c.ctx().waitTicks(45);
                int cd = c.onClient(mc -> (Integer) Mod.staticCall(BC, "lastCooldownTicks"));
                List<Long> ticks = new ArrayList<>();
                for (JsonObject e : c.hx().events(since2, "attack_entity")) {
                    if (e.has("name") && e.get("name").getAsString().equals(miss)) {
                        ticks.add(e.get("tick").getAsLong());
                    }
                }
                List<Long> g = gaps(ticks);
                int bound = Math.max(cd, rtt + 3) + 1;
                c.note("+" + lag + " ms: missed mob attacked at server ticks " + ticks + ", gaps " + g + " (cooldown " + cd
                        + ", bound " + bound + ")");
                c.check(cd == 5, "+" + lag + " ms: Attack Speed 100 gave a cooldown of " + cd + " ticks, want 5 - nothing tested");
                c.check(ticks.size() >= 3, "+" + lag + " ms: a mob every click missed was attacked only " + ticks.size()
                        + " time(s) in 45 ticks");
                c.check(g.stream().allMatch(x -> x <= bound), "+" + lag + " ms: a retry after a miss came later than "
                        + bound + " ticks (cooldown " + cd + ", round trip " + rtt + "): gaps " + g);
                c.check(g.stream().allMatch(x -> x >= cd - 1), "+" + lag + " ms: retries came faster than the weapon allows: " + g);
                clearDecoys(c);
                n++;
            }
        } finally {
            c.onClient(mc -> {
                dev.testkit.harness.Latency.remove();
                return null;
            });
            atkTab(c, null);
            clearDecoys(c);
            c.hx().removeStands();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> autoBloodCampLabels(Minecraft mc) {
        try {
            Object tab = Mod.cls("gui.tab.AutoBloodCampTab").getConstructor().newInstance();
            List<net.minecraft.client.gui.components.AbstractWidget> ws =
                    (List<net.minecraft.client.gui.components.AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300,
                            (Runnable) () -> {
                            });
            List<String> out = new ArrayList<>();
            for (net.minecraft.client.gui.components.AbstractWidget w : ws) {
                out.add(net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString()));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The Trigger Offset row: hidden while Never Miss is on, back (same value) when it is off; the search still finds it. */
    @SuppressWarnings("unchecked")
    private static void neverMissTab(Session c) {
        if (!Mod.isCheat()) {
            List<String> labels = c.onClient(HxBloodCampCases::autoBloodCampLabels);
            c.note("legit: Auto Blood Camp tab builds " + labels);
            c.check(labels.isEmpty(), "legit jar: the cheat-only Auto Blood Camp tab built rows " + labels);
            return;
        }
        try (HxKit.Settings s = base(c)) {
            clearDecoys(c); // a blood mob an earlier case left near the landing spot is a real target
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "NeverMiss", false);
            setNeverMiss(c, false, 5);
            List<String> off = c.onClient(HxBloodCampCases::autoBloodCampLabels);
            setNeverMiss(c, true, 5);
            List<String> on = c.onClient(HxBloodCampCases::autoBloodCampLabels);
            List<String> hits = c.onClient(mc -> {
                try {
                    Object tab = Mod.cls("gui.tab.AutoBloodCampTab").getConstructor().newInstance();
                    return (List<String>) Mod.call(tab, "searchHits", "trigger offset");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            int[] eff = c.onClient(mc -> new int[]{(Integer) Mod.call(Mod.cfg(BC_CFG), "getTriggerOffsetTicks"),
                    (Integer) Mod.staticCall(BC, "effectiveTriggerOffsetTicks", Mod.cfg(BC_CFG))});
            setNeverMiss(c, false, eff[0]);
            List<String> back = c.onClient(HxBloodCampCases::autoBloodCampLabels);
            c.note("Never Miss OFF rows " + off + "; ON rows " + on + "; search hits with it ON " + hits + "; saved offset "
                    + eff[0] + ", in force " + eff[1] + "; OFF again " + back);
            c.check(off.stream().anyMatch(l -> l.startsWith("Trigger Offset: +5 ticks")), "Never Miss OFF: no Trigger Offset row");
            c.check(on.stream().noneMatch(l -> l.startsWith("Trigger Offset")), "Never Miss ON: Trigger Offset still shown");
            c.check(on.stream().anyMatch(l -> l.startsWith("Never Miss")), "Never Miss ON: the Never Miss row is gone");
            c.check(!hits.isEmpty(), "Never Miss ON: the menu search no longer finds Trigger Offset");
            c.check(eff[0] == 5 && eff[1] == 0, "Never Miss ON: saved offset " + eff[0] + " (want 5 kept), in force " + eff[1]
                    + " (want 0)");
            c.check(back.stream().anyMatch(l -> l.startsWith("Trigger Offset: +5 ticks")), "Never Miss OFF again: the row did not"
                    + " come back with its value");
        }
    }

    // ---- untestbugs-1109 (item 16b): Work Just Outside Blood Room, and his own actions in the same tick ----------------

    /** 4.5 blocks past the Blood Room's west wall (x -425): inside Work Just Outside's 6; 7.5 past it is outside. */
    private static final double NEAR_OUT_X = -429.5;
    private static final double FAR_OUT_X = -432.5;

    /**
     * Work Just Outside Blood Room: OFF (default) the Trigger Bot and the Aura do nothing outside his tile; ON they act
     * from 4.5 blocks past the wall and still not from 7.5 blocks past it. Cheat build only.
     */
    /** Floor under the spots outside the Blood Room's west wall: the test world has none there and the player fell to y 67. */
    private static void outsidePlatform(Session c, String block) {
        c.server().command("fill -434 150 -421 -427 150 -418 " + block);
    }

    private static void outsideRoom(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "TriggerBotEnabled", true);
            outsidePlatform(c, "minecraft:stone");
            watcher(c, WATCHER_IN);
            // A shortbow: 9 blocks from the mob is out of melee reach; the Trigger Bot uses it (a use_item per shot).
            holding(c, SHORTBOW);
            standAt(c, NEAR_OUT_X, PZ, 0f, 0f);
            long s0 = c.hx().head();
            Trip off = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("option OFF, 4.5 past the wall: " + fmt(off));
            c.check(off.tracked && !off.inRoom && off.clicks == 0 && useItemsSince(c, s0).isEmpty(),
                    "option OFF: outside his tile Blood Camp clicked " + off.clicks + " time(s), inRoom " + off.inRoom);
            s.with(BC_CFG, "WorkOutside", true);
            standAt(c, NEAR_OUT_X, PZ, 0f, 0f);
            long s1 = c.hx().head();
            Trip near = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("option ON, 4.5 past the wall: " + fmt(near));
            c.check(near.inRoom && near.clicks >= 1 && !useItemsSince(c, s1).isEmpty(),
                    "option ON, 4.5 blocks past the wall: inRoom " + near.inRoom + ", clicks " + near.clicks + ", server use_item "
                            + useItemsSince(c, s1).size() + " - it did not act");
            standAt(c, FAR_OUT_X, PZ, 0f, 0f);
            Trip far = trip(c, Mob.HURTABLE, true, 20, null);
            c.note("option ON, 7.5 past the wall: " + fmt(far));
            c.check(!far.inRoom && far.clicks == 0, "option ON, 7.5 blocks past the wall: inRoom " + far.inRoom + ", clicks "
                    + far.clicks + " (the margin is 6)");
        } finally {
            outsidePlatform(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    /**
     * bctrigger-holditems-1204 (killer560: "will not attack the things if I am holding things like Ice Spray, Last Breath,
     * Ragnarok Axe, a gyro"): the Trigger Bot runs with his shortbow (it acts), then sends nothing while an ability item or a
     * plain bow is held, then acts again with the shortbow. Cheat build only.
     */
    private static void holdItems(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        String[] ids = {"ICE_SPRAY_WAND", "STARRED_LAST_BREATH", "RAGNAROCK_AXE", "GYROKINETIC_WAND", "BONZO_STAFF"};
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "WorkOutside", true);
            outsidePlatform(c, "minecraft:stone");
            watcher(c, WATCHER_IN);
            holding(c, SHORTBOW);
            standAt(c, NEAR_OUT_X, PZ, 0f, 0f);
            Trip base = trip(c, Mob.HURTABLE, true, 20, null);
            c.check(base.inRoom && base.clicks >= 1, "shortbow: the Trigger Bot did not act (in room " + base.inRoom + ", clicks " + base.clicks + ") - nothing tested");
            for (int i = 0; i <= ids.length; i++) {
                String id = i < ids.length ? ids[i] : "";
                holding(c, i < ids.length ? "minecraft:stick[minecraft:custom_data={id:\"" + id + "\"}]" : "minecraft:bow");
                standAt(c, NEAR_OUT_X, PZ, 0f, 0f);
                long s0 = c.hx().head();
                Trip t = trip(c, Mob.HURTABLE, true, 20, null);
                String what = i < ids.length ? id : "a plain bow";
                c.note(what + ": " + fmt(t));
                c.check(t.inRoom && t.clicks == 0 && t.attacks == 0 && useItemsSince(c, s0).isEmpty(),
                        "holding " + what + ": the Trigger Bot clicked " + t.clicks + " time(s), " + useItemsSince(c, s0).size() + " use_item on the wire");
            }
            holding(c, SHORTBOW);
            standAt(c, NEAR_OUT_X, PZ, 0f, 0f);
            Trip again = trip(c, Mob.HURTABLE, true, 20, null);
            c.check(again.clicks >= 1, "back on the shortbow the Trigger Bot did not act again (clicks " + again.clicks + ")");
        } finally {
            outsidePlatform(c, "minecraft:air");
            c.hx().removeStands();
        }
    }

    /**
     * 1206-bloodtrigger-bestweapon: Best Weapon with a better bow in hotbar 3. From a sword it swaps (the control: one
     * swap, slot 3 on the wire); with each ability item or a plain bow in hand it never swaps away, through the yield
     * his own slot change starts and a whole mob trip with the Aura and the Trigger Bot on. Cheat build only.
     */
    private static void bestWeaponKeeps(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        String[] ids = {"ICE_SPRAY_WAND", "STARRED_LAST_BREATH", "RAGNAROCK_AXE", "GYROKINETIC_WAND", "BONZO_STAFF",
                "JERRY_STAFF", "FIRE_VEIL_WAND", "FIRE_FREEZE_STAFF"};
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true)
                    .with(BC_CFG, "NeverMiss", true).with(BC_CFG, "WorkOutside", true).with(BC_CFG, "BestWeapon", true);
            outsidePlatform(c, "minecraft:stone");
            watcher(c, WATCHER_IN);
            c.server().command("item replace entity @a hotbar.3 with " + BEST_BOW);
            for (int i = -1; i <= ids.length; i++) {
                String what = i < 0 ? "a sword (control)" : i < ids.length ? ids[i] : "a plain bow";
                int sw0 = intStat(c, "weaponSwaps");
                long h0 = c.hx().head();
                holding(c, i < 0 ? "minecraft:diamond_sword[lore=[\"Damage: +100\"]]"
                        : i < ids.length ? "minecraft:stick[minecraft:custom_data={id:\"" + ids[i] + "\"}]" : "minecraft:bow");
                c.ctx().waitTicks(45); // past the 2 s Best Weapon yields to his own slot change
                standAt(c, NEAR_OUT_X, PZ, 90f, 0f);
                Trip t = trip(c, Mob.HURTABLE, false, 20, null);
                int held = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                int sw = intStat(c, "weaponSwaps") - sw0;
                List<Integer> wire = new ArrayList<>();
                for (JsonObject e : c.hx().events(h0, "held")) {
                    wire.add(e.get("slot").getAsInt());
                }
                c.note(what + ": " + fmt(t) + ", held " + held + ", swaps " + sw + ", server held-slot changes " + wire);
                c.check(t.inRoom(), what + ": the mob trip never counted him in the room - nothing tested");
                if (i < 0) {
                    c.check(sw == 1 && held == 3 && wire.contains(3), "control: from a sword Best Weapon made " + sw
                            + " swap(s), held " + held + ", wire " + wire + " (want one swap to hotbar 3) - nothing tested");
                } else {
                    c.check(sw == 0 && held == 0 && !wire.contains(3), "holding " + what + ": Best Weapon swapped away ("
                            + sw + " swap(s), held " + held + ", wire " + wire + ")");
                }
            }
        } finally {
            outsidePlatform(c, "minecraft:air");
            c.server().command("clear @a");
            c.server().command("kill @e[tag=bc1015]");
            c.hx().removeStands();
        }
    }

    /** The 1125-same-bloodcamp-nevermiss cases: the Trigger Bot run of {@link #sameTickOutside} with Never Miss on. */
    private static boolean sameNeverMiss;
    /** The 1129-same-bloodmiss cases: Miss Percent 100, and the early click must have gone out. */
    private static boolean sameMiss;
    /** The 1129-same-bloodbest cases: Best Weapon on, a harder shortbow in hotbar 3, and its swap must have gone out. */
    private static boolean sameBest;
    /** The 1127-same-bloodaura-aimbank cases: the Aura (Rotate) run of {@link #sameTickOutside} with Human Turn Paths on. */
    private static boolean sameBank;

    // ---- 1127 Human Turn Paths ---------------------------------------------------------------------------------------

    /** One Aura turn of {@link #aimBankAb}: what it measured. */
    private record AbRun(String mode, double total, int firstMove, int onTarget, int moving, Double attack, long[] bank,
                         int offGrid, double minErr) {
        String text() {
            return String.format(Locale.ROOT, "%s: turned %.1f deg, first move tick %d, on target from tick %d (%s), %d moving"
                            + " ticks, first server attack %s ticks before the mob was due, closest %.2f deg, %d tick step(s) off the grid,"
                            + " bank %d path(s) / %d frames / %d off-grid frames / %d fallback(s)", mode, total, firstMove, onTarget,
                    onTarget < 0 ? "never" : (onTarget - firstMove) * 50 + " ms after the first move", moving,
                    attack == null ? "none" : String.valueOf(attack), minErr, offGrid, bank[0], bank[1], bank[2], bank[3]);
        }
    }

    /**
     * Human Turn Paths A/B (mod aimbank-player-1127): the 180 turn (the landing spot ~70 degrees to his right, a husk that
     * dies to one hit) three times: switch OFF (the formula turn, untouched: no bank path played), switch ON with no bank
     * on disk (falls back to the formula, silently), switch ON with the subset bank loaded (the turn follows a bank path:
     * it moved, every frame and tick step is a whole number of mouse counts, it lands inside the target and the Aura
     * clicks). Reports each turn's on-target and click times. Legit jar: nothing turns with the switch on.
     */
    private static void aimBankAb(Session c) {
        boolean cheat = Mod.isCheat();
        try (HxKit.Settings s = base(c)) {
            if (cheat) {
                s.with(BC_CFG, "AuraEnabled", true);
            }
            s.with(BC_CFG, "HumanTurnPaths", false);
            boolean freshOff = c.onClient(mc -> {
                try {
                    java.lang.reflect.Constructor<?> k = Mod.cls(BC_CFG).getDeclaredConstructor();
                    k.setAccessible(true); // BloodCampConfig's constructor is private (a singleton)
                    Object fresh = k.newInstance();
                    return !(Boolean) Mod.call(fresh, "isHumanTurnPaths");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(freshOff, "a fresh Blood Camp config has Human Turn Paths ON (must default OFF)");
            watcher(c, WATCHER_IN);
            double g = c.onClient(HxBloodCampCases::gcd);
            List<AbRun> runs = new ArrayList<>();
            for (int mode = 0; mode < 3; mode++) {
                boolean on = mode > 0;
                final int m = mode;
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(BC_CFG), "setHumanTurnPaths", on);
                    if (m == 2) {
                        try {
                            dev.testkit.gametest.AimBankFixture.load();
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    } else {
                        dev.testkit.gametest.AimBankFixture.unload();
                    }
                    return null;
                });
                stand(c, AWAY_YAW, 10f);
                Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
                Trip t = trip(c, Mob.FRAGILE, false, 10, null);
                long[] bank = cheat ? c.onClient(mc -> (long[]) Mod.staticCall(BC, "auraBankStats")) : new long[4];
                List<float[]> st = steps(t.looks);
                double total = 0;
                int moving = 0;
                int firstMove = -1;
                int offGrid = 0;
                for (int i = 0; i < st.size(); i++) {
                    float[] d = st.get(i);
                    double mv = Math.hypot(d[0], d[1]);
                    total += mv;
                    if (mv > 1e-4) {
                        moving++;
                        if (firstMove < 0) {
                            firstMove = i + 1;
                        }
                        for (float v : d) {
                            double counts = v / g;
                            if (Math.abs(counts - Math.round(counts)) > 0.02) {
                                offGrid++;
                            }
                        }
                    }
                }
                // On target: the body look within the husk's angular half width (0.4 blocks) of its upper chest.
                Vec3 chest = t.end == null ? null : t.end.add(0, 1.4, 0);
                int onTarget = -1;
                double minErr = Double.NaN;
                if (chest != null) {
                    Vec3 to = chest.subtract(eye);
                    double half = Math.toDegrees(Math.atan2(0.4, to.length()));
                    minErr = 999;
                    for (int i = 0; i < t.looks.size(); i++) {
                        Vec3 dir = Vec3.directionFromRotation(t.looks.get(i)[1], t.looks.get(i)[0]);
                        double err = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dir.dot(to.normalize())))));
                        minErr = Math.min(minErr, err);
                        if (onTarget < 0 && err < half) {
                            onTarget = i;
                        }
                    }
                }
                Double attack = t.serverLead(); // the Aura clicks on the kill timer: lead of its first server attack before due
                AbRun r = new AbRun(mode == 0 ? "switch OFF" : mode == 1 ? "switch ON, no bank" : "switch ON, bank", total, firstMove,
                        onTarget, moving, attack, bank, offGrid, minErr);
                c.note(r.text());
                runs.add(r);
                if (!cheat) {
                    c.check(total < 0.01, "legit jar (" + r.mode + "): he was turned " + total + " degrees");
                }
            }
            if (!cheat) {
                return;
            }
            AbRun off = runs.get(0);
            AbRun none = runs.get(1);
            AbRun bank = runs.get(2);
            c.check(off.bank[0] == 0 && off.bank[3] == 0, "switch OFF still asked the bank (" + off.bank[0] + " paths, "
                    + off.bank[3] + " fallbacks): OFF must be the formula untouched");
            c.check(off.total >= 40 && off.attack != null, "switch OFF: the formula turn did not run or click - nothing to compare");
            c.check(none.bank[0] == 0 && none.bank[3] >= 1 && none.total >= 40 && none.attack != null,
                    "switch ON with no bank: want the formula turn (0 paths, a fallback) and a click: " + none.text());
            c.check(bank.bank[0] >= 1, "switch ON with the bank: no bank path was played - the feature did not act");
            c.check(bank.bank[1] >= 5, "switch ON with the bank: only " + bank.bank[1] + " frames moved the look on a bank path");
            c.check(bank.bank[2] == 0, bank.bank[2] + " bank frame step(s) are not whole mouse counts");
            c.check(bank.offGrid == 0, bank.offGrid + " tick step(s) of the bank turn are not whole mouse counts");
            c.check(bank.total >= 40, "switch ON with the bank: turned only " + bank.total + " degrees");
            c.check(bank.onTarget >= 0, "switch ON with the bank: the look never came inside the target (closest "
                    + bank.minErr + " deg)");
            c.check(bank.attack != null, "switch ON with the bank: the Aura never clicked");
            c.note(String.format(Locale.ROOT, "A/B first server attack before due: formula %s ticks, bank %s ticks;"
                            + " on target after the first move: formula %d ms, bank %d ms", off.attack, bank.attack,
                    off.onTarget < 0 ? -1 : (off.onTarget - off.firstMove) * 50, bank.onTarget < 0 ? -1 : (bank.onTarget - bank.firstMove) * 50));
        } finally {
            c.onClient(mc -> {
                dev.testkit.gametest.AimBankFixture.unload();
                return null;
            });
            c.hx().removeStands();
        }
    }

    private static void sameTickOutside(Session c, dev.testkit.gametest.SameTick.Act act, int who) {
        sameTickOutside(c, act, who, 0);
    }

    private static final double WALK_X = -405.5;
    private static final String WALK_PLATFORM = "fill -432 150 -425 -394 150 -395 ";

    /** {@code mode}: 0 = the Aura / Trigger Bot just outside the room, 1 = the Aura with Move Around inside it, 2 = 1 plus his own keys and a jump,
     *  3 = 1 with Wall Corner: he waits in the corner, walks out for each mob and the Aura clicks it. */
    private static void sameTickOutside(Session c, dev.testkit.gametest.SameTick.Act act, int who, int mode) {
        if (!Mod.isCheat()) {
            return;
        }
        dev.testkit.gametest.SameTick st = null;
        dev.testkit.gametest.TeleportHold hold = null;
        try (HxKit.Settings s = base(c)) {
            // who: 0 = Trigger Bot, 1 = Aura / Rotate, 2 = Aura / No Rotate (killer560, 2026-11-18: the two are exclusive, the
            // aura ones at their fastest: Never Miss, 100 Attack Speed, the between-hits clicks on).
            if (who == 0) {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "WorkOutside", true);
                if (sameNeverMiss) {
                    s.with(BC_CFG, "NeverMiss", true);
                }
            } else {
                s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", who == 1).with(BC_CFG, "AuraLookSpeed", 10)
                        .with(BC_CFG, "NeverMiss", true).with(BC_CFG, "WorkOutside", mode == 0).with(BC_CFG, "MoveAround", mode != 0).with(BC_CFG, "WallCorner", mode == 3)
                        .custom(() -> Mod.staticCall(BC, "setHumanClicks", true), () -> Mod.staticCall(BC, "setHumanClicks", false));
                rememberAs(100);
                if (sameBank) {
                    s.with(BC_CFG, "HumanTurnPaths", true).custom(() -> {
                        try {
                            dev.testkit.gametest.AimBankFixture.load();
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    }, dev.testkit.gametest.AimBankFixture::unload);
                }
            }
            if (sameMiss) {
                s.with(BC_CFG, "MissPercent", 100);
                c.onClient(mc -> Mod.staticCall(BC, "resetMissStats"));
            }
            if (sameBest) {
                s.with(BC_CFG, "BestWeapon", true);
            }
            if (mode != 0) {
                c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
                if (mode == 3) {
                    cornerWalls(c, CORNER_X, CORNER_Z, 1, 1, "minecraft:stone");
                }
                walkReset(c);
            } else {
                outsidePlatform(c, "minecraft:stone");
            }
            c.server().command("item replace entity @a hotbar.5 with stick");
            watcher(c, WATCHER_IN);
            holding(c, SHORTBOW); // slot 0 selected; the swap goes between it and the stick in slot 5
            if (sameBest) {
                c.server().command("item replace entity @a hotbar.3 with " + BEST_BOW);
                c.ctx().waitTicks(3);
            }
            int swaps0 = intStat(c, "weaponSwaps");
            standAt(c, mode == 3 ? -413.5 : mode != 0 ? WALK_X : NEAR_OUT_X, mode == 3 ? -411.5 : mode != 0 ? -417.5 : PZ, who == 0 ? 0f : 90f, 0f); // the aura turns him; the Trigger Bot is aimed by the case
            if (mode == 3) {
                c.check(waitWalk(c, W_IN_CORNER, 200), "Wall Corner: he never stood in the corner before the first mob (state " + walkState(c) + ") - nothing tested");
            }
            int aura0 = who == 0 ? 0 : intStat(c, "auraAttacks");
            int[] keyAt = {-1, -1};
            boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
            // ATTACK needs his crosshair on an entity within his reach (3 blocks; the husk is 9 away): an INVISIBLE NoAI zombie 1.6
            // blocks ahead on his look (an invisible thing never holds the Trigger Bot's line of fire; a visible one would).
            java.util.function.IntConsumer attackStep = act != dev.testkit.gametest.SameTick.Act.ATTACK ? null : i -> {
                if (i == 0) {
                    Vec3 end = c.onClient(mc -> endVector());
                    Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
                    // No Rotate never turns the camera: the crosshair target is on his own look, not toward the mob.
                    Vec3 dir = who == 2 ? c.onClient(mc -> mc.player.getLookAngle()) : end.add(0, 1.4, 0).subtract(eye).normalize();
                    Vec3 at = eye.add(dir.scale(1.6));
                    c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f {Tags:[\"bc1015\"],NoAI:1b,"
                            + "NoGravity:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,active_effects:[{id:\"minecraft:invisibility\",duration:99999,show_particles:0b}]}", at.x, at.y - 1.0, at.z));
                } else if (mode == 3) {
                    // he walks out of the corner and back: the mob stays in his crosshair
                    c.server().command("execute as @p at @s anchored eyes positioned ^ ^ ^1.6 run tp @e[type=zombie,tag=bc1015,limit=1] ~ ~-1 ~");
                }
            };
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
            int closeAt = (firstWave ? 40 : 0) + 30;
            st = c.onClient(mc -> dev.testkit.gametest.SameTick.start(act,
                    act == dev.testkit.gametest.SameTick.Act.ATTACK ? (who == 2 ? 6 : 2) : 1, // No Rotate yields its turn to his hand while he attacks every other tick
                    // SWAP: his hand alternates the bow and a stick every tick and the Trigger Bot clicks every 10, so tick parity decides
                    // which he holds at all of a run's clicks; with the stick its click is a swing (26.3 punch, 26.2 swing), not a use.
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket || who == 0
                            && act == dev.testkit.gametest.SameTick.Act.SWAP && (p.getClass().getSimpleName().equals("ServerboundPunchPacket")
                            || p.getClass().getSimpleName().equals("ServerboundSwingPacket")), 0, 5));
            int clicks = 0;
            // TP: ActionGate keeps the Aura quiet for the tick of a server position packet (flaghunt-1110 B, 35c61b6b9, after these
            // rows were written), so his accept and its click can never share one. Both runs prove the hold (it was ready in an
            // accept's tick, sent nothing, clicked later); run 3 is the control with the quiet lifted, where they must share.
            dev.testkit.gametest.SameTick tpTick = st;
            hold = tp ? c.onClient(mc -> dev.testkit.gametest.TeleportHold.start(tpTick, "BLOOD_CAMP")) : null;
            dev.testkit.gametest.TeleportHold h = hold;
            String heldReport = null;
            // The Trigger Bot's early miss goes only with no entity in his crosshair, his attack only with one: they can never share
            // a tick. Runs 1 and 2 prove it is withheld while he attacks; run 3, with no target for him, is the control that sends it.
            boolean missHeld = sameMiss && who == 0 && attackStep != null;
            for (int run = 0; run < (tp || missHeld ? 3 : 2); run++) { // the second run of the feature right after the first
                final int runNo = run;
                int done0 = tpTick.done();
                boolean noTarget = missHeld && run == 2;
                nextServerStep = noTarget ? null : attackStep; // per run: trip() clears it and kills its target (run 2 had none until 12-02)
                if (tp) {
                    c.onClient(mc -> {
                        h.reset();
                        if (runNo == 2) {
                            h.lift();
                        }
                        return null;
                    });
                    // Two ticks in three. No Rotate turns in one tick and clicks in the next, so a fixed pattern can
                    // lock onto it and never meet a click: every tick until three met (held, or shared in the control), then two in
                    // five, over a longer stay.
                    nextServerStep = i -> {
                        if (i >= 30 && (who != 2 ? i % 3 != 0 : (runNo == 2 ? h.shared() : h.held()) < 3 || i % 5 < 2)) {
                            c.server().command("execute at @p run tp @p ~ ~ ~");
                        }
                    };
                }
                if (sameMiss && who == 0 || mode == 3) {
                    nextSummonDelay = 3; // the mob at its due tick: the Trigger Bot's early click is at a crosshair with no mob in it yet
                }
                Trip t = trip(c, Mob.HURTABLE, who == 0, (mode != 0 ? 40 : 20) + (tp && who == 2 ? 80 : 0), act != dev.testkit.gametest.SameTick.Act.CLICK && mode != 2 ? null : (tick, mc) -> {
                    if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                        // A container open holds the Trigger Bot and the Aura (ActionGate): his clicks go, then it closes and they act.
                        if (tick == 0) {
                            dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        } else if (tick == closeAt) {
                            mc.player.closeContainer();
                        }
                    }
                    if (mode == 2) {
                        herKeys(mc, tick, keyAt, runNo);
                    }
                });
                c.note(act + " run " + (run + 1) + ": " + fmt(t));
                if (sameBank) {
                    long[] bs = c.onClient(mc -> (long[]) Mod.staticCall(BC, "auraBankStats"));
                    c.note(String.format(Locale.ROOT, "run %d bank: %d turn path(s), %d frames moved, %d off the count grid, %d formula fallback(s)",
                            run + 1, bs[0], bs[1], bs[2], bs[3]));
                    // Run 2 starts already on the mob: its approach is a sub-degree correction, below the bank's smallest path,
                    // so the formula takes it (a fallback, counted) - the bank-on path still plans and runs beside his action.
                    c.check(bs[0] >= 1 && bs[1] >= 5 || run >= 1 && bs[3] >= 1, act + " run " + (run + 1) + ": no bank turn ran (" + bs[0] + " paths, " + bs[1]
                            + " frames) - the same-tick case did not test Human Turn Paths");
                    c.check(bs[2] == 0, bs[2] + " bank frame(s) were not whole mouse counts");
                }
                int acted = who == 0 ? t.clicks : intStat(c, "auraAttacks") - aura0 - clicks;
                c.check(t.inRoom && acted >= 1, act + " run " + (run + 1) + ": the " + (who == 0 ? "Trigger Bot" : "Aura") + " did not act (inRoom "
                        + t.inRoom + ", clicks " + acted + ") - nothing tested");
                c.check(who == 0 || t.clicks == 0, "the Trigger Bot clicked " + t.clicks + " time(s) with the Aura on (they are exclusive)");
                if (who == 2) {
                    c.check(!t.everTurning, "No Rotate: the humanized turn ran");
                }
                if (mode == 2 && run == 0) {
                    c.check(keyAt[0] >= 0 && keyAt[1] == keyAt[0], "his keys were held but Move Around still pressed keys (" + keyAt[0] + " -> " + keyAt[1] + ")");
                }
                clicks += acted;
                c.note(act + " run " + (run + 1) + ": his own action went in " + (tpTick.done() - done0) + " time(s)");
                c.check(attackStep == null || noTarget || tpTick.done() > done0, "ATTACK run " + (run + 1) + ": he never had an entity in his crosshair (nothing tested)");
                if (missHeld && run == 1) {
                    int[] m = c.onClient(mc -> (int[]) Mod.staticCall(BC, "missStats"));
                    c.check(m[1] >= 2 && m[2] == 0, "ATTACK: want both early misses planned and withheld while he attacks the mob in his crosshair: " + java.util.Arrays.toString(m));
                }
                if (tp) {
                    String r = c.onClient(mc -> h.report());
                    c.note("TP run " + (run + 1) + (run == 2 ? " (control, the gate's quiet tick lifted): " : ": ") + r);
                    if (run < 2) {
                        heldReport = tpTick.report();
                        c.check(h.held() > 0 && h.actedAfter() > 0 && h.shared() == 0 && h.odd() == 0, "TP run " + (run + 1)
                                + ": want the ready Aura held in accept ticks and clicking afterwards, never in one (" + r + ")");
                        c.check(tpTick.both() == 0, "TP: the Aura's packet shared a server tick with his accept (" + heldReport + ")");
                    } else {
                        c.check(h.shared() > 0 && tpTick.both() > 0, "TP control: with the quiet lifted the Aura still never clicked in an"
                                + " accept's tick - the teleports do not meet its clicks, so the held ticks prove nothing (" + r + ")");
                    }
                }
            }
            if (tp) {
                c.note("Blood Camp TP, the two held runs: " + heldReport);
            }
            dev.testkit.gametest.SameTick done = st;
            st = null;
            c.onClient(mc -> {
                done.close();
                return null;
            });
            c.note("Blood Camp " + act + ": " + done.report());
            c.note("Blood Camp " + act + ": the feature's first server tick was " + done.firstFeature());
            c.note("Blood Camp " + act + ": the feature's server ticks:" + done.featureTickList());
            c.note("Blood Camp " + act + ": his action's server ticks:" + done.playerTickList());
            if (mode != 0) {
                int kt = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
                double tr = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
                c.note("Move Around: " + kt + " key ticks, " + String.format(Locale.ROOT, "%.1f", tr) + " blocks");
                c.check(kt > 0 && tr > 1.0, "Move Around never moved him (key ticks " + kt + ", blocks " + tr + ") - nothing tested");
                if (mode == 3) {
                    int ct = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "cornerTicks"));
                    c.note("Wall Corner: " + ct + " ticks stood in the corner");
                    c.check(ct > 0 && tr > 4.0, "Wall Corner: he never waited in the corner and walked out (" + ct + " corner ticks, " + tr + " blocks) - nothing tested");
                }
            }
            c.check(done.done() > 0, act + ": his action never went in (nothing tested)");
            if (sameBest) {
                int sw = intStat(c, "weaponSwaps") - swaps0;
                c.note("Best Weapon: " + sw + " swap(s) to hotbar 3");
                if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                    // his own swaps every few ticks win: it must not swap back after each (it did 203 times before the yield)
                    c.check(sw <= 3, "SWAP: Best Weapon swapped back " + sw + " times while he swapped himself (want it to yield)");
                } else {
                    c.check(sw >= 1, act + ": Best Weapon never swapped to the harder bow (nothing tested)");
                }
            }
            if (sameMiss) {
                int[] m = c.onClient(mc -> (int[]) Mod.staticCall(BC, "missStats"));
                c.note("Miss Percent 100: " + java.util.Arrays.toString(m) + " (rolls, planned, early clicks, kills after one)");
                c.check(m[2] >= 1, act + ": Miss Percent 100 sent no early click (nothing tested): " + java.util.Arrays.toString(m));
            }
            c.check(done.featureWindows() >= 2, act + ": only " + done.featureWindows() + " server ticks carried the feature's"
                    + " attack on the wire for " + clicks + " clicks (want one per run)");
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                c.check(done.playerWindows() > 0, "CLICK: his container clicks never reached the wire");
            } else {
                String why = done.verdict("Blood Camp " + act);
                c.check(why == null, why);
            }
        } finally {
            if (hold != null) {
                hold.close();
            }
            if (st != null) {
                dev.testkit.gametest.SameTick left = st;
                c.onClient(mc -> {
                    left.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                dev.testkit.compat.McCompat.setScreen(mc, null);
                return null;
            });
            nextServerStep = null;
            c.server().command("kill @e[tag=bc1015]");
            if (mode != 0) {
                if (mode == 3) {
                    cornerWalls(c, CORNER_X, CORNER_Z, 1, 1, "minecraft:air");
                }
                c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
                c.onClient(mc -> {
                    Mod.staticCall(WALK, "reset");
                    Mod.setField(WALK, "heldForTest", null);
                    mc.options.keyUp.setDown(false);
                    mc.options.keyJump.setDown(false);
                    return null;
                });
            } else {
                outsidePlatform(c, "minecraft:air");
            }
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }

    private static final String WALK = "bloodcamp.BloodCampWalk";

    // ---- bloodcamp-boomer-1129 --------------------------------------------------------------------------------------

    /** A shortbow with Damage on its lore: Best Weapon's pick over the plain SHORTBOW (no stats, score 0). */
    private static final String BEST_BOW = "minecraft:bow[lore=[\"Damage: +310\",\"Strength: +50\",\"Crit Damage: +25%\","
            + "\"Shortbow: Instantly shoots!\"]]";

    /**
     * 1129-bloodbest-pick: the scores ((5 + Damage) x (1 + Strength/100) x (1 + Crit Damage/100); a plain bow 0, a sword by
     * its lore), then the Aura with Best Weapon OFF never swaps, and ON swaps to the best slot before its click.
     */
    private static void bestPick(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true).with(BC_CFG, "NeverMiss", true).with(BC_CFG, "WorkOutside", true);
            outsidePlatform(c, "minecraft:stone");
            watcher(c, WATCHER_IN);
            holding(c, SHORTBOW);
            c.server().command("item replace entity @a hotbar.1 with minecraft:bow[lore=[\"Damage: +900\"]]");
            c.server().command("item replace entity @a hotbar.2 with minecraft:diamond_sword[lore=[\"Damage: +100\",\"Strength: +100\"]]");
            c.server().command("item replace entity @a hotbar.3 with " + BEST_BOW);
            c.ctx().waitTicks(3);
            double[] sc = c.onClient(mc -> (double[]) Mod.staticCall(BC, "weaponScores"));
            c.note("scores " + java.util.Arrays.toString(sc));
            double want3 = (5 + 310) * 1.5 * 1.25;
            c.check(sc.length == 9 && sc[0] == 0 && sc[1] == 0 && Math.abs(sc[2] - 210) < 0.01 && Math.abs(sc[3] - want3) < 0.01,
                    "scores " + java.util.Arrays.toString(sc) + " (want plain shortbow 0, plain bow 0, sword 210, best bow " + want3 + ")");
            int sw0 = intStat(c, "weaponSwaps");
            standAt(c, NEAR_OUT_X, PZ, 90f, 0f);
            Trip off = trip(c, Mob.HURTABLE, false, 20, null);
            int heldOff = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
            c.note("Best Weapon OFF: " + fmt(off) + ", held " + heldOff);
            c.check(intStat(c, "weaponSwaps") == sw0 && heldOff == 0, "Best Weapon OFF still swapped (held " + heldOff + ")");
            s.with(BC_CFG, "BestWeapon", true);
            standAt(c, NEAR_OUT_X, PZ, 90f, 0f);
            Trip on = trip(c, Mob.HURTABLE, false, 20, null);
            int heldOn = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
            int sw = intStat(c, "weaponSwaps") - sw0;
            c.note("Best Weapon ON: " + fmt(on) + ", held " + heldOn + ", swaps " + sw);
            c.check(on.inRoom() && on.clicks() + intStat(c, "auraAttacks") > 0, "Best Weapon ON: the Aura did not act - nothing tested");
            c.check(sw == 1 && heldOn == 3, "Best Weapon ON: " + sw + " swap(s), held " + heldOn + " (want one swap to hotbar 3)");
        } finally {
            outsidePlatform(c, "minecraft:air");
            c.server().command("clear @a");
            c.server().command("kill @e[tag=bc1015]");
            c.hx().removeStands();
        }
    }

    /**
     * 1129-bloodaura-silverfish: in the room with no blood mob, the Aura with Kill Silverfish ON turns to a silverfish and
     * hits it; OFF it leaves one alone; ON with a blood mob trip running it still clicks the blood mob.
     */
    private static void auraSilverfish(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true).with(BC_CFG, "AuraLookSpeed", 10).with(BC_CFG, "NeverMiss", true);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:diamond_sword");
            standAt(c, WALK_X, -417.5, 0f, 0f);
            int[] off = silverfishRound(c);
            c.note("Kill Silverfish OFF: targets +" + off[0] + ", attacks +" + off[1] + ", alive " + off[2]);
            c.check(off[0] == 0 && off[2] == 1, "Kill Silverfish OFF still went for the silverfish (" + java.util.Arrays.toString(off) + ")");
            s.with(BC_CFG, "AuraSilverfish", true);
            standAt(c, WALK_X, -417.5, 0f, 0f);
            int[] on = silverfishRound(c);
            c.note("Kill Silverfish ON: targets +" + on[0] + ", attacks +" + on[1] + ", alive " + on[2]);
            c.check(on[0] > 0 && on[1] > 0, "Kill Silverfish ON never hit the silverfish (" + java.util.Arrays.toString(on) + ")");
            // A blood mob trip with a fresh silverfish beside him: the blood mob is still clicked.
            c.server().command("execute at @p run summon silverfish ~-2 ~ ~ {NoAI:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b,Tags:[\"bc1015\"]}");
            int a0 = intStat(c, "auraAttacks");
            holding(c, SHORTBOW);
            Trip t = trip(c, Mob.HURTABLE, false, 20, null);
            c.note("trip with a silverfish by him: " + fmt(t));
            c.check(t.inRoom() && intStat(c, "auraAttacks") > a0, "with a silverfish by him the Aura never clicked the blood mob");
        } finally {
            c.server().command("kill @e[tag=bc1015]");
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }

    /** One silverfish 2 blocks in front of him for 60 ticks: {targets picked, aura attacks, still alive 0/1}. */
    private static int[] silverfishRound(Session c) {
        c.server().command("kill @e[type=silverfish]");
        int t0 = intStat(c, "silverfishTargets");
        int a0 = intStat(c, "auraAttacks");
        c.server().command("execute at @p run summon silverfish ~ ~ ~2 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Health:1f,Tags:[\"bc1015\"]}");
        c.ctx().waitTicks(60);
        int alive = c.onClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.Silverfish.class,
                mc.player.getBoundingBox().inflate(8), net.minecraft.world.entity.LivingEntity::isAlive).size());
        c.server().command("kill @e[type=silverfish]");
        return new int[]{intStat(c, "silverfishTargets") - t0, intStat(c, "auraAttacks") - a0, alive};
    }

    /**
     * His own keys in the Aura's walk: a jump at tick 15 and forward held on ticks 20-30 (reported to Move Around as his
     * physical keys). While they are down it must press nothing of its own: its key-tick counter must not move.
     */
    private static void herKeys(Minecraft mc, int tick, int[] keyAt, int run) {
        if (tick == 15) {
            mc.options.keyJump.setDown(true);
        } else if (tick == 16) {
            mc.options.keyJump.setDown(false);
        } else if (tick == 20) {
            Mod.setField(WALK, "heldForTest", java.util.Set.of("key.forward"));
            mc.options.keyUp.setDown(true);
        } else if (tick == 22 && run == 0) {
            keyAt[0] = (Integer) Mod.staticCall(WALK, "keyTicks");
        } else if (tick == 30) {
            if (run == 0) {
                keyAt[1] = (Integer) Mod.staticCall(WALK, "keyTicks");
            }
            mc.options.keyUp.setDown(false);
            Mod.setField(WALK, "heldForTest", null);
        }
    }

    /**
     * Move Around: {@code kind} 0 = on (he walks from 15 blocks out to inside the ring, stays in the room, never leaves a
     * floor), 1 = off (no key pressed, he does not move), 2 = on while his own forward key is "held" (nothing pressed by it).
     */
    private static void auraWalk(Session c, int kind) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", kind != 1);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            watcher(c, WATCHER_IN);
            standAt(c, kind == 3 ? -429.5 : WALK_X, -417.5, 90f, 0f); // 3: just outside the room's west wall
            int[] atLeave = {-1, -1};
            boolean[] keyHeldAfter = {false};
            if (kind == 4) {
                nextServerStep = i -> {
                    if (i == 30) {
                        c.server().command("tp @p -429.5 151 -417.5"); // out of the room mid-walk
                    }
                };
            }
            c.onClient(mc -> {
                Mod.staticCall(WALK, "resetStats");
                if (kind == 2) {
                    Mod.setField(WALK, "heldForTest", java.util.Set.of("key.forward"));
                }
                return null;
            });
            Vec3 start = c.onClient(mc -> mc.player.position());
            double[] lo = {1e9};
            double[] far = {0};
            Trip t = trip(c, Mob.NONE, false, 60, (tick, mc) -> {
                Vec3 e = endVector();
                if (e != null) {
                    lo[0] = Math.min(lo[0], Math.hypot(mc.player.getX() - e.x, mc.player.getZ() - e.z));
                }
                far[0] = Math.max(far[0], Math.max(Math.abs(mc.player.getX() + 409), Math.abs(mc.player.getZ() + 409)));
                if (kind == 4 && mc.player.getX() < -426.0) { // outside now: from the second tick on nothing may be held or pressed
                    if (atLeave[0] < 0) {
                        atLeave[0] = (Integer) Mod.staticCall(WALK, "keyTicks");
                        atLeave[1] = 0;
                    } else if (++atLeave[1] > 2) {
                        keyHeldAfter[0] |= mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown()
                                || mc.options.keyRight.isDown() || mc.options.keyJump.isDown();
                    }
                }
            });
            Vec3 end = c.onClient(mc -> mc.player.position());
            double moved = Math.hypot(end.x - start.x, end.z - start.z);
            int kt = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
            double tr = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
            c.note("walk kind " + kind + ": moved " + String.format(Locale.ROOT, "%.1f", moved) + " blocks, closest to the landing " + String.format(Locale.ROOT, "%.1f", lo[0])
                    + ", farthest from the room middle " + String.format(Locale.ROOT, "%.1f", far[0]) + ", key ticks " + kt + ", pressed distance " + String.format(Locale.ROOT, "%.1f", tr));
            c.check(t.tracked, "the trip was never tracked - nothing tested");
            if (kind == 0) {
                c.check(kt > 0 && moved > 3.0, "Move Around did not walk him (" + moved + " blocks, " + kt + " key ticks)");
                c.check(lo[0] <= 9.0, "he never came inside the ring (closest " + lo[0] + " of 8.5)");
                c.check(far[0] <= 14.0, "he left the safe part of the room (" + far[0] + " from the middle, 13 allowed)");
            } else if (kind == 4) {
                c.check(atLeave[0] >= 0, "he never left the room - nothing tested");
                c.check(kt > 0, "it never walked him before he left - nothing tested");
                c.check(!keyHeldAfter[0], "a movement key stayed down after he left the Blood room");
                c.check(kt <= atLeave[0] + 3, "it kept pressing keys outside the room (" + kt + " key ticks, " + atLeave[0] + " when he left)");
            } else {
                c.check(kt == 0 && moved < 0.3, "Move Around " + (kind == 3 ? "pressed keys outside the room" : kind == 1 ? "was off" : "was overridden by his key") + " but pressed " + kt + " key ticks / moved " + moved);
                c.check(kind != 1 || !(Boolean) c.onClient(mc -> mc.options.keyUp.isDown() || mc.options.keyDown.isDown()
                        || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown()), "a movement key is held with Move Around off");
            }
        } finally {
            nextServerStep = null;
            c.onClient(mc -> {
                Mod.setField(WALK, "heldForTest", null);
                return null;
            });
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.hx().removeStands();
        }
    }

    /** A primed TNT beside him: Move Around walks him away from it (and counts a flee); the TNT is removed before it goes off. */
    private static void auraWalkTnt(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", true);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            watcher(c, WATCHER_IN);
            standAt(c, -409.5, -409.5, 90f, 0f);
            c.onClient(mc -> Mod.staticCall(WALK, "resetStats"));
            Vec3 at = c.onClient(mc -> mc.player.position());
            c.server().command(String.format(Locale.ROOT, "summon tnt %.2f %.2f %.2f {fuse:80,Tags:[\"bc1015\"]}", at.x + 2.0, at.y, at.z));
            double d0 = 2.0;
            double best = d0;
            for (int i = 0; i < 40; i++) {
                c.ctx().waitTicks(1);
                best = Math.max(best, c.onClient(mc -> {
                    var tnts = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.PrimedTnt.class, mc.player.getBoundingBox().inflate(30));
                    return tnts.isEmpty() ? 0.0 : Math.hypot(tnts.get(0).getX() - mc.player.getX(), tnts.get(0).getZ() - mc.player.getZ());
                }));
            }
            c.server().command("kill @e[type=tnt]");
            int flees = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "tntFlees"));
            c.note("TNT dodge: flee ticks " + flees + ", farthest from the TNT " + String.format(Locale.ROOT, "%.1f", best));
            c.check(flees > 0, "Move Around never saw the primed TNT - nothing tested");
            c.check(best > 4.5, "he did not walk away from the TNT (farthest " + best + " from 2.0)");
        } finally {
            c.server().command("kill @e[type=tnt]");
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.hx().removeStands();
        }
    }

    // ---- bloodaura-rotate-1118 --------------------------------------------------------------------------------------

    /** Trigger Bot and Aura are exclusive (setters, saved file), the Rotation default and its save, and the Aura really
     *  acts while the Trigger Bot does not. */
    private static void auraExclusive(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.field(BC_CFG, "CONFIG_PATH"));
        byte[] before = java.nio.file.Files.exists(file) ? java.nio.file.Files.readAllBytes(file) : null;
        java.nio.file.Files.createDirectories(file.getParent());
        try (HxKit.Settings s = base(c)) {
            boolean[] r = c.onClient(mc -> {
                Object cfg = Mod.cfg(BC_CFG);
                Mod.call(cfg, "setTriggerBotEnabled", true);
                Mod.call(cfg, "setAuraEnabled", true);
                boolean a1 = (Boolean) Mod.call(cfg, "getTriggerBotRaw");
                boolean a2 = (Boolean) Mod.call(cfg, "getAuraRaw");
                Mod.call(cfg, "setTriggerBotEnabled", true);
                boolean b1 = (Boolean) Mod.call(cfg, "getTriggerBotRaw");
                boolean b2 = (Boolean) Mod.call(cfg, "getAuraRaw");
                return new boolean[]{a1, a2, b1, b2};
            });
            c.check(!r[0] && r[1], "Aura ON did not turn the Trigger Bot off (trigger " + r[0] + ", aura " + r[1] + ")");
            c.check(r[2] && !r[3], "Trigger Bot ON did not turn the Aura off (trigger " + r[2] + ", aura " + r[3] + ")");
            // A saved file with both ON loads as Aura ON, Trigger Bot OFF; no auraRotate key = Rotate (the old behavior).
            java.nio.file.Files.writeString(file, "{\"enabled\":true,\"triggerBotEnabled\":true,\"auraEnabled\":true}");
            boolean[] l = c.onClient(mc -> {
                Mod.staticCall(BC_CFG, "load");
                Object cfg = Mod.cfg(BC_CFG);
                return new boolean[]{(Boolean) Mod.call(cfg, "getTriggerBotRaw"), (Boolean) Mod.call(cfg, "getAuraRaw"),
                        (Boolean) Mod.call(cfg, "isAuraRotate")};
            });
            c.check(!l[0] && l[1], "a file with both ON loaded trigger " + l[0] + ", aura " + l[1] + " (want off, on)");
            c.check(l[2], "an old file without auraRotate did not load as Rotate");
            java.nio.file.Files.writeString(file, "{\"enabled\":true,\"auraEnabled\":true,\"auraRotate\":false}");
            boolean noRot = c.onClient(mc -> {
                Mod.staticCall(BC_CFG, "load");
                return !(Boolean) Mod.call(Mod.cfg(BC_CFG), "isAuraRotate");
            });
            c.check(noRot, "auraRotate false in the file did not load as No Rotate");
            c.onClient(mc -> {
                Mod.call(Mod.cfg(BC_CFG), "setAuraRotate", true);
                Mod.call(Mod.cfg(BC_CFG), "save");
                return null;
            });
            String json = java.nio.file.Files.readString(file);
            c.check(json.contains("\"auraRotate\": true"), "the saved file lacks auraRotate true: " + json);
        } finally {
            if (before != null) {
                java.nio.file.Files.write(file, before);
            } else {
                java.nio.file.Files.deleteIfExists(file);
            }
            c.onClient(mc -> {
                Mod.staticCall(BC_CFG, "load");
                return null;
            });
        }
        // The Trigger Bot is asked for first and the Aura second: the Aura acts, the Trigger Bot does not click.
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "TriggerBotEnabled", true).with(BC_CFG, "AuraEnabled", true);
            c.check(!c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(BC_CFG), "getTriggerBotRaw")), "Trigger Bot still ON with the Aura on");
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            int aura0 = intStat(c, "auraAttacks");
            Trip t = trip(c, Mob.FRAGILE, false, 40, null);
            int aura = intStat(c, "auraAttacks") - aura0;
            c.note("aura on, trigger bot asked for first: " + fmt(t) + ", aura attacks " + aura);
            c.check(aura >= 1, "the Aura never clicked - nothing tested");
            c.check(t.clicks == 0, "the Trigger Bot clicked " + t.clicks + " time(s) while the Aura was on");
        } finally {
            c.hx().removeStands();
        }
    }

    /** No Rotate: no humanized turn, the camera never moves, the body snaps to the mob in one tick (a big step) and is given
     *  back, and the click lands on the mob. */
    private static void auraNoRotate(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", false);
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            List<float[]> views = new ArrayList<>();
            List<Boolean> held = new ArrayList<>();
            int aura0 = intStat(c, "auraAttacks");
            Trip t = trip(c, Mob.FRAGILE, false, 40, (i, mc) -> {
                views.add(new float[]{(Float) Mod.staticCall(VF, "viewYaw"), (Float) Mod.staticCall(VF, "viewPitch")});
                held.add((Boolean) Mod.staticCall(VF, "isHeld"));
            });
            int aura = intStat(c, "auraAttacks") - aura0;
            double maxStep = 0;
            for (float[] d : steps(t.looks)) {
                maxStep = Math.max(maxStep, Math.abs(d[0]));
            }
            int heldTicks = 0;
            double viewMove = 0;
            for (int i = 0; i < held.size(); i++) {
                if (held.get(i)) {
                    heldTicks++;
                    viewMove = Math.max(viewMove, Math.abs(net.minecraft.util.Mth.wrapDegrees(views.get(i)[0] - AWAY_YAW))
                            + Math.abs(views.get(i)[1] - 10f));
                }
            }
            float[] last = t.looks.get(t.looks.size() - 1);
            double backOff = Math.abs(net.minecraft.util.Mth.wrapDegrees(last[0] - AWAY_YAW)) + Math.abs(last[1] - 10f);
            c.note(String.format(Locale.ROOT, "No Rotate: biggest one-tick yaw step %.1f, camera held %d ticks and moved %.3f deg, "
                    + "body %.2f deg off at the end; aura attacks %d; %s", maxStep, heldTicks, viewMove, backOff, aura, fmt(t)));
            c.check(aura >= 1 && !t.serverAttacks.isEmpty(), "the Aura never hit the mob (attacks " + aura + ", server " + t.serverAttacks + ")");
            c.check(!t.everTurning, "No Rotate ran the humanized turn");
            c.check(maxStep > 30, "the body did not snap (biggest one-tick step " + maxStep + "); a humanized turn is capped at 26");
            c.check(heldTicks >= 1 && viewMove < 0.01, "the camera was not held still (held " + heldTicks + " ticks, moved " + viewMove + ")");
            c.check(backOff < 0.6, "the body was not given back under the camera (" + backOff + " deg off)");
        } finally {
            c.hx().removeStands();
        }
    }

    /** Pre-aim: the Rotate Aura starts turning as soon as a spot is known (long before the kill timer), and a kill in progress
     *  is finished before it turns to a spot posted meanwhile. */
    private static void auraPreAim(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true);
            watcher(c, WATCHER_IN);
            // 1. Idle: the spot is posted, the look must be moving within a reaction time (3-6 ticks) while the mob is ~40 ticks away.
            stand(c, AWAY_YAW, 10f);
            Trip t = trip(c, Mob.FRAGILE, false, 10, null);
            int firstMove = -1;
            List<float[]> st = steps(t.looks);
            for (int i = 0; i < st.size() && firstMove < 0; i++) {
                if (Math.hypot(st.get(i)[0], st.get(i)[1]) > 1e-3) {
                    firstMove = i;
                }
            }
            c.note("idle: first look movement " + firstMove + " ticks after the spot was tracked; " + fmt(t));
            c.check(firstMove >= 0 && firstMove <= 12, "the Aura did not start turning when the spot was posted (first move at " + firstMove + ")");
            // 2. Mid-kill: a second spot is posted while the first mob (3 HP, three hits) is being killed.
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
            int dueTick = (int) Math.ceil((firstWave ? 40 : 0) + 38 + 0.8);
            stand(c, AWAY_YAW, 10f);
            String mobTex = c.onClient(mc -> anyOf(Mod.field(Mod.ROOT + "bloodcamp.BloodCampData", "MOB_SKULL_TEXTURES")));
            String[] second = {null};
            double x0 = -420.5 - (firstWave ? 16.1 : 11.9) - 1.0;
            nextServerStep = i -> {
                if (i == dueTick + 2) {
                    second[0] = c.hx().stand(x0, 151.0, -427.5, null, "marker", false, "invisible", false, "helmet", head(mobTex));
                }
                if (second[0] != null && i > dueTick + 2 && i <= dueTick + 5) {
                    c.hx().call("entity.nudge", "uuid", second[0], "dx", 1.2);
                }
            };
            List<Boolean> alive = new ArrayList<>();
            List<Boolean> onMob = new ArrayList<>();
            // Mob one's landing, pinned at the first tick: endVector() returns any tracked trip's, so once the second spot is
            // tracked it could hand back that one's empty spot and read mob one as dead (bloodMobs is a hash map).
            Vec3[] firstEnd = {null};
            Trip k = trip(c, Mob.WEAK, false, 80, (i, mc) -> {
                if (firstEnd[0] == null) {
                    firstEnd[0] = endVector();
                }
                Vec3 e = firstEnd[0];
                if (e == null) {
                    alive.add(false);
                    onMob.add(false);
                    return;
                }
                AABB box = new AABB(e.x - 0.3, e.y, e.z - 0.3, e.x + 0.3, e.y + 1.95, e.z + 0.3);
                alive.add(!mc.level.getEntities((net.minecraft.world.entity.Entity) null, box.inflate(0.5),
                        en -> en instanceof net.minecraft.world.entity.LivingEntity && en.isAlive()
                                && !(en instanceof net.minecraft.world.entity.decoration.ArmorStand)).isEmpty());
                onMob.add(bodyHits(mc, box.inflate(0.4)));
            });
            if (second[0] != null) {
                c.hx().call("entity.remove", "uuid", second[0]);
            }
            int aliveTicks = 0;
            int aliveOn = 0;
            for (int i = dueTick + 3; i < alive.size(); i++) {
                if (alive.get(i)) {
                    aliveTicks++;
                    if (onMob.get(i)) {
                        aliveOn++;
                    }
                }
            }
            c.note("mid-kill: while mob one lived after the second spot was posted, the body was on it " + aliveOn + " of " + aliveTicks
                    + " ticks; " + fmt(k));
            c.check(second[0] != null && aliveTicks >= 5, "nothing tested: the first mob was dead " + aliveTicks + " ticks after the second spot");
            c.check(aliveOn >= aliveTicks * 0.9, "the Aura turned away from the mob it was killing (on it " + aliveOn + " of " + aliveTicks + ")");
        } finally {
            c.hx().removeStands();
        }
    }

    // ---- 1129: bloodcamp-move-1129 (killer560's walking camp of 11-29) ------------------------------------------------
    // "before the kill timer it doesnt need to exactly follow them", "dont aim at his head", "sometimes it locks dead on
    // it while rotating looking like kill aura", "the 180 flicks look kind of off", "preimptivley go back to the middle",
    // "look around a hair and follow where watcher is doing sometimes or just sit still", "add in a miss percent".

    private static final String GAZE = "bloodcamp.BloodCampGaze";

    /** Degrees between his body look and the line from his eye to {@code p}. */
    private static double errDeg(Minecraft mc, Vec3 p) {
        float[] l = look(mc, p);
        return Math.hypot(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - l[0]), mc.player.getXRot() - l[1]);
    }

    /** Opens the Kill Popup's kill timer {@code inTicks} from now (0 or less = open already); needs a greeting. */
    private static void killTimerIn(Minecraft mc, int inTicks) {
        long elapsed = (Long) Mod.staticCall(BC_MT, "elapsedSinceGreeting");
        int lead = (Integer) Mod.call(Mod.cfg(BC_CFG), "getKillPopupLeadTicks");
        Mod.setField(BC_MT, "moveAtElapsed", elapsed + lead + inTicks);
    }

    /**
     * Item 1. A mob stands on its spot with the kill timer closed for 90 ticks: the look stays near it but is not pinned
     * (mean error at least 1.5 degrees, under half a degree at most a fifth of the time, never over 60 away). Then the
     * timer opens 20 ticks later and the first Aura click still goes within 3 ticks of it, never before.
     */
    private static void moveLoose(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Aura");
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true);
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            stand(c, AWAY_YAW, 10f);
            greet(c);
            c.onClient(mc -> {
                killTimerIn(mc, 3000);
                return null;
            });
            c.ctx().waitTicks(2);
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
            int due = (int) Math.ceil((firstWave ? 40 : 0) + 38 + 0.8);
            int openSet = due + 105;
            int a0 = intStat(c, "auraAttacks");
            List<Double> err = new ArrayList<>();
            int[] firstAttack = {-1};
            int[] openAt = {-1};
            Trip t = trip(c, Mob.HURTABLE, false, 150, (tick, mc) -> {
                Vec3 p = (Vec3) Mod.staticCall(BC, "lastAuraPoint");
                err.add(p == null ? -1.0 : errDeg(mc, p));
                if (tick == openSet) {
                    killTimerIn(mc, 20);
                }
                // The gate as the mod sees it, read in the same client tick as the click count (the case's own tick count drifts under load).
                if (openAt[0] < 0 && tick > openSet
                        && (Boolean) Mod.staticCall(BC_MT, "killTimerAllows", Mod.staticCall(BC, "effectiveTriggerOffsetTicks", Mod.cfg(BC_CFG)))) {
                    openAt[0] = tick;
                }
                if (firstAttack[0] < 0 && (Integer) Mod.staticCall(BC, "auraAttacks") > a0) {
                    firstAttack[0] = tick;
                }
            });
            double sum = 0;
            double max = 0;
            int n = 0;
            int pinned = 0;
            for (int i = due + 15; i < openSet - 2 && i < err.size(); i++) {
                double e = err.get(i);
                if (e < 0) {
                    continue;
                }
                n++;
                sum += e;
                max = Math.max(max, e);
                if (e < 0.5) {
                    pinned++;
                }
            }
            double mean = n == 0 ? 0 : sum / n;
            int late = firstAttack[0] - openAt[0];
            c.note(String.format(Locale.ROOT, "kill timer closed, mob on its spot: %d ticks, mean aim error %.2f deg, max %.1f, under 0.5 deg on %d ticks;"
                    + " timer opened at tick %d (set at %d to open 20 later), first Aura click at tick %d (%d ticks after it); %s", n, mean, max, pinned, openAt[0], openSet, firstAttack[0], late, fmt(t)));
            c.check(openAt[0] > openSet + 10, "nothing tested: the kill timer opened at tick " + openAt[0] + ", set at " + openSet);
            c.check(t.tracked && n >= 60, "nothing tested: the Aura had a target on only " + n + " ticks before the kill timer");
            c.check(mean >= 1.5, "before the kill timer the look was pinned on the mob (mean error " + mean + " deg, want 1.5 or more)");
            c.check(pinned <= n / 5, "before the kill timer the look sat dead on the mob " + pinned + " of " + n + " ticks");
            c.check(max <= 60.0, "before the kill timer the look left the mob's direction (" + max + " deg off)");
            c.check(firstAttack[0] >= 0, "the Aura never clicked after the kill timer opened");
            c.check(late >= 0 && late <= 3,"the first click came " + late + " ticks after the kill timer opened (want 0..3)");
            c.check(!t.serverAttacks.isEmpty(), "no attack reached the server");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "worldChanged");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /** Item 3. A giant is aimed at about a normal mob's eye height above its feet, a normal mob at its upper chest as before. */
    private static void moveGiant(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try {
            c.server().command(String.format(Locale.ROOT, "summon giant %.1f 151 %.1f {Tags:[\"bc1015\"],NoAI:1b,NoGravity:1b,Silent:1b,PersistenceRequired:1b}", PX - 8, PZ));
            c.server().command(String.format(Locale.ROOT, "summon husk %.1f 151 %.1f {Tags:[\"bc1015\"],NoAI:1b,NoGravity:1b,Silent:1b,PersistenceRequired:1b}", PX - 4, PZ + 3));
            c.waitUntil("the giant is there", mc -> {
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e.getClass().getSimpleName().equals("Giant")) {
                        return true;
                    }
                }
                return false;
            }, 100);
            double[] r = c.onClient(mc -> {
                double[] out = {-1, -1, -1, -1, -1};
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    boolean giant = e.getClass().getSimpleName().equals("Giant");
                    if (!giant && !(e.getClass().getSimpleName().equals("Husk"))) {
                        continue;
                    }
                    Vec3 p = (Vec3) Mod.staticCall(BC, "aimPoint", e, e.getId());
                    if (giant) {
                        out[0] = p.y - e.getY();
                        out[1] = e.getBoundingBox().getYsize();
                        out[2] = Math.hypot(p.x - e.getX(), p.z - e.getZ());
                    } else {
                        out[3] = p.y - e.getY();
                        out[4] = e.getBoundingBox().getYsize();
                    }
                }
                return out;
            });
            c.note(String.format(Locale.ROOT, "giant %.1f blocks tall: aimed %.2f above its feet, %.2f from its middle; husk %.2f tall: aimed %.2f above its feet",
                    r[1], r[0], r[2], r[4], r[3]));
            c.check(r[1] > 6.0 && r[4] > 1.5, "nothing tested: no giant / husk on the client");
            c.check(r[0] >= 1.3 && r[0] <= 1.95, "the giant is aimed at " + r[0] + " blocks above its feet (want about 1.6, not its head)");
            c.check(r[2] <= 0.12, "the aim on the giant is " + r[2] + " blocks off its middle");
            c.check(r[3] >= r[4] * 0.6 && r[3] <= r[4] * 0.85, "a normal mob is no longer aimed at its upper chest (" + r[3] + " of " + r[4] + ")");
        } finally {
            c.server().command("kill @e[tag=bc1015]");
        }
    }

    /**
     * Item 4. He strafes left and right (his own keys) for 120 ticks while the Aura holds an unkillable mob: the look is
     * never dead on it for long (at most 8 ticks in a row under 0.2 degrees, mean error 0.3 or more while moving), no tick
     * turns over 40 degrees or speeds up by more than 15.5, and the hits keep landing (the body's look on the mob at
     * least 80% of the moving ticks, the Aura still attacking).
     */
    private static void moveWalkAim(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true).with(BC_CFG, "MoveAround", false);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            standAt(c, -412.5, -417.5, 90f, 0f);
            boolean firstWave = c.onClient(mc -> (Boolean) Mod.staticCall("bloodcamp.BloodCampMoveTimer", "isFirstSpawns"));
            int from = (int) Math.ceil((firstWave ? 40 : 0) + 38 + 0.8) + 20;
            int a0 = intStat(c, "auraAttacks");
            List<double[]> rows = new ArrayList<>(); // {error, moved, onMob, attacks}
            Vec3[] last = {null};
            Trip t = trip(c, Mob.INVULNERABLE, false, 150, (tick, mc) -> {
                if (tick >= from) {
                    boolean left = (tick - from) / 12 % 2 == 0;
                    mc.options.keyLeft.setDown(left);
                    mc.options.keyRight.setDown(!left);
                }
                Vec3 p = (Vec3) Mod.staticCall(BC, "lastAuraPoint");
                Vec3 pos = mc.player.position();
                Vec3 e = endVector();
                boolean on = e != null && bodyHits(mc, new AABB(e.x - 0.3, e.y, e.z - 0.3, e.x + 0.3, e.y + 1.95, e.z + 0.3).inflate(0.1));
                rows.add(new double[]{p == null ? -1 : errDeg(mc, p), last[0] == null ? 0 : pos.distanceTo(last[0]), on ? 1 : 0,
                        (Integer) Mod.staticCall(BC, "auraAttacks") - a0});
                last[0] = pos;
            });
            c.onClient(mc -> {
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                return null;
            });
            List<float[]> st = steps(t.looks);
            int moving = 0;
            int on = 0;
            int run = 0;
            int longest = 0;
            double sum = 0;
            double maxStep = 0;
            double maxAccel = 0;
            for (int i = from + 8; i < rows.size(); i++) {
                double[] r = rows.get(i);
                if (r[0] < 0 || r[1] < 0.03) {
                    run = 0;
                    continue;
                }
                moving++;
                sum += r[0];
                on += (int) r[2];
                run = r[0] < 0.2 ? run + 1 : 0;
                longest = Math.max(longest, run);
                if (i - 1 < st.size() && i >= 2) {
                    double step = Math.abs(st.get(i - 1)[0]);
                    maxStep = Math.max(maxStep, step);
                    maxAccel = Math.max(maxAccel, step - Math.abs(st.get(i - 2)[0]));
                }
            }
            double mean = moving == 0 ? 0 : sum / moving;
            int attacksMoving = rows.isEmpty() ? 0 : (int) (rows.get(rows.size() - 1)[3] - rows.get(Math.min(rows.size() - 1, from + 8))[3]);
            c.note(String.format(Locale.ROOT, "strafing with the Aura on a mob: %d moving ticks, mean aim error %.2f deg, longest run under 0.2 deg %d ticks,"
                    + " biggest yaw step %.1f deg, biggest speed-up %.1f deg, look on the mob %d of %d, Aura attacks while strafing %d", moving, mean, longest,
                    maxStep, maxAccel, on, moving, attacksMoving));
            c.check(t.tracked && moving >= 60, "nothing tested: he moved on only " + moving + " ticks with an Aura target");
            c.check(mean >= 0.3, "the aim while walking has no human error (mean " + mean + " deg, want 0.3 or more)");
            c.check(longest <= 8, "the look sat dead on the mob " + longest + " ticks in a row while he walked (8 allowed)");
            c.check(maxStep <= 40.6 && maxAccel <= 16.0, "the turn while walking was too sharp (step " + maxStep + ", speed-up " + maxAccel + ")");
            c.check(on >= moving * 0.8, "the look left the mob while he walked (on it " + on + " of " + moving + " ticks): hits would miss");
            c.check(attacksMoving >= 5, "the Aura stopped hitting while he walked (" + attacksMoving + " attacks)");
        } finally {
            c.onClient(mc -> {
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                return null;
            });
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.hx().removeStands();
        }
    }

    /**
     * Item 5. Four turns of about 175 degrees to a mob's spot: each takes 7 to 22 ticks, its fastest tick is 12 to 40
     * degrees, it starts and ends slower than half its fastest tick, the fastest tick is in its first 60%, no two take
     * the same time, the pitch leaves the straight line (an arc) at least once, and every mob still dies.
     */
    private static void moveFlick(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true);
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            java.util.Set<Integer> lengths = new java.util.HashSet<>();
            double arc = 0;
            StringBuilder sb = new StringBuilder();
            for (int run = 0; run < 4; run++) {
                stand(c, 26.6f - 175f, 4f); // inside -180..180: the server teleport wraps the yaw, and a client 360 off it is a Grim AimModulo360 flag of the case itself
                nextSummonDelay = 0; // the mob three ticks before due: one summoned at once is taken for the last run's (its spot is kept a while)
                Trip t = trip(c, Mob.FRAGILE, false, 12, null);
                List<float[]> st = steps(t.looks);
                int a = -1;
                for (int i = 0; i < st.size() && a < 0; i++) {
                    if (Math.abs(st.get(i)[0]) > 0.7) {
                        a = i;
                    }
                }
                c.check(a >= 0, "run " + run + ": the Aura never turned");
                if (a < 0) {
                    return;
                }
                int b = a;
                double total = 0;
                double peak = 0;
                int peakAt = a;
                while (b < st.size() && Math.abs(st.get(b)[0]) > 0.7) {
                    double d = Math.abs(st.get(b)[0]);
                    total += d;
                    if (d > peak) {
                        peak = d;
                        peakAt = b;
                    }
                    b++;
                }
                int n = b - a;
                double first = Math.abs(st.get(a)[0]);
                double lastStep = Math.abs(st.get(b - 1)[0]);
                float p0 = t.looks.get(a)[1];
                float p1 = t.looks.get(b)[1];
                for (int i = a; i <= b; i++) {
                    double line = p0 + (p1 - p0) * (i - a) / (double) Math.max(1, n);
                    arc = Math.max(arc, Math.abs(t.looks.get(i)[1] - line));
                }
                lengths.add(n);
                sb.append(String.format(Locale.ROOT, " [%d: %.0f deg in %d ticks, peak %.1f at tick %d, first %.1f, last %.1f]", run, total, n, peak, peakAt - a + 1, first, lastStep));
                c.check(total >= 120, "run " + run + ": nothing tested, the turn was only " + total + " degrees");
                c.check(n >= 7 && n <= 22, "run " + run + ": a " + (int) total + " degree turn took " + n + " ticks (want 7..22)");
                c.check(peak >= 12 && peak <= 40.6, "run " + run + ": fastest tick " + peak + " degrees (want 12..40)");
                c.check(first <= peak * 0.6 && lastStep <= peak * 0.5, "run " + run + ": not eased (first " + first + ", last " + lastStep + ", peak " + peak + ")");
                c.check(peakAt - a <= n * 0.6, "run " + run + ": the fastest tick came late (" + (peakAt - a + 1) + " of " + n + ")");
                c.check(!t.serverAttacks.isEmpty(), "run " + run + ": the mob was never hit after the turn");
                for (float[] l : t.looks) {
                    c.check(l[1] >= -90f && l[1] <= 90f, "pitch out of range: " + l[1]);
                }
            }
            c.note("180-degree turns:" + sb + "; biggest pitch arc " + String.format(Locale.ROOT, "%.2f", arc) + " deg");
            c.check(lengths.size() >= 2, "every turn took the same number of ticks: " + lengths);
            c.check(arc >= 0.5, "no turn left the straight line in pitch (arc " + arc + " deg)");
        } finally {
            c.hx().removeStands();
        }
    }

    /**
     * Items 6 and 7. After a kill with no mob out the look goes to the middle of the landing spots within 45 ticks (the
     * middle is set 60 or more degrees from the kill). Then 2400 idle ticks: each of still / middle / Watcher / look
     * around happens, there is a fully still stretch of 25 ticks or more, he is neither frozen nor always moving, no tick
     * turns over 26.5 degrees and 95% of them under 8. A new mob after that is still killed.
     */
    private static void moveIdle(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true);
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            stand(c, 26.6f, 0f);
            greet(c);
            Vec3 mid = new Vec3(PX + 1.0, 153.0, PZ + 9.0);
            c.onClient(mc -> {
                killTimerIn(mc, -5);
                Mod.setField(BC, "midX", mid.x * 200);
                Mod.setField(BC, "midY", (mid.y - 1.5) * 200);
                Mod.setField(BC, "midZ", mid.z * 200);
                Mod.setField(BC, "midN", 200);
                Mod.setField(BC, "middle", null);
                Mod.staticCall(GAZE, "resetStats");
                return null;
            });
            c.ctx().waitTicks(2);
            int a0 = intStat(c, "auraAttacks");
            int[] killAt = {-1};
            double[] atKill = {-1};
            List<Double> toMid = new ArrayList<>();
            Trip t = trip(c, Mob.FRAGILE, false, 70, (tick, mc) -> {
                Vec3 m = (Vec3) Mod.staticCall(BC, "landingMiddle");
                double e = errDeg(mc, m);
                toMid.add(e);
                if (killAt[0] < 0 && (Integer) Mod.staticCall(BC, "auraAttacks") > a0) {
                    killAt[0] = tick;
                    atKill[0] = e;
                }
            });
            int back = -1;
            for (int i = Math.max(0, killAt[0]); killAt[0] >= 0 && i < toMid.size() && back < 0; i++) {
                if (toMid.get(i) <= 14.0) {
                    back = i - killAt[0];
                }
            }
            c.note(String.format(Locale.ROOT, "after the kill (tick %d, look %.0f deg from the landing middle): back within 14 deg of the middle after %d ticks; %s",
                    killAt[0], atKill[0], back, fmt(t)));
            c.check(killAt[0] >= 0 && !t.serverAttacks.isEmpty(), "nothing tested: the mob was never hit");
            c.check(atKill[0] >= 30.0, "nothing tested: the kill was only " + atKill[0] + " degrees from the middle");
            c.check(back >= 0 && back <= 45, "after the kill the look did not go back to the middle of the landing spots (" + back + " ticks, 45 allowed)");
            // The long idle stretch.
            List<float[]> looks = new ArrayList<>();
            for (int i = 0; i < 2400; i++) {
                looks.add(c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()}));
                c.ctx().waitTicks(1);
            }
            List<float[]> st = steps(looks);
            int still = 0;
            int run = 0;
            int longestStill = 0;
            double maxStep = 0;
            List<Double> mags = new ArrayList<>();
            for (float[] d : st) {
                double m = Math.hypot(d[0], d[1]);
                mags.add(m);
                maxStep = Math.max(maxStep, Math.abs(d[0]));
                if (m < 1e-4) {
                    still++;
                    run++;
                    longestStill = Math.max(longestStill, run);
                } else {
                    run = 0;
                }
            }
            java.util.Collections.sort(mags);
            double p95 = mags.get((int) (mags.size() * 0.95));
            int[] starts = c.onClient(mc -> new int[]{(Integer) Mod.staticCall(GAZE, "starts", 0), (Integer) Mod.staticCall(GAZE, "starts", 1),
                    (Integer) Mod.staticCall(GAZE, "starts", 2), (Integer) Mod.staticCall(GAZE, "starts", 3)});
            long[] in = c.onClient(mc -> new long[]{(Long) Mod.staticCall(GAZE, "ticksIn", 0), (Long) Mod.staticCall(GAZE, "ticksIn", 1),
                    (Long) Mod.staticCall(GAZE, "ticksIn", 2), (Long) Mod.staticCall(GAZE, "ticksIn", 3)});
            c.note(String.format(Locale.ROOT, "2400 idle ticks: still/middle/Watcher/around started %s times, ticks in each %s; look still on %d ticks (longest stretch %d),"
                    + " biggest yaw step %.1f deg, 95%% of steps under %.2f deg", java.util.Arrays.toString(starts), java.util.Arrays.toString(in), still, longestStill, maxStep, p95));
            for (int k = 0; k < 4; k++) {
                c.check(starts[k] >= 1, "idle action " + k + " (0 still, 1 middle, 2 Watcher, 3 look around) never happened in 2400 ticks: " + java.util.Arrays.toString(starts));
            }
            c.check(longestStill >= 25, "the look never sat fully still (longest " + longestStill + " ticks)");
            c.check(still >= st.size() / 5 && still <= st.size() * 9 / 10, "idle look is " + (still < st.size() / 5 ? "always moving" : "frozen") + " (still on " + still + " of " + st.size() + ")");
            c.check(maxStep <= 26.6 && p95 <= 8.0, "idle looks were too fast (biggest step " + maxStep + ", 95% under " + p95 + ")");
            // It breaks off for a mob.
            Trip k = trip(c, Mob.FRAGILE, false, 15, null);
            c.note("a mob after the idle stretch: " + fmt(k));
            c.check(k.tracked && !k.serverAttacks.isEmpty(), "a mob that came during an idle look was not killed");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(BC_MT, "worldChanged");
                Mod.setField(BC, "midN", 0);
                Mod.setField(BC, "midX", 0.0);
                Mod.setField(BC, "midY", 0.0);
                Mod.setField(BC, "midZ", 0.0);
                Mod.setField(BC, "middle", null);
                Mod.staticCall(GAZE, "reset");
                return null;
            });
            c.hx().removeStands();
        }
    }

    /**
     * Miss Percent. The roll: 20,000 kills at 10 / 30 / 50 / 80 come out within 5 points of the percent, never three
     * misses in a row under 50 or four under 75. At 0 a kill sends no early click and rolls nothing. At 100 with the
     * Aura every kill gets exactly one early click 2-4 ticks before its own, and every early click is followed by the
     * kill; with the Trigger Bot alone (his look on the spot, the mob landing at its due tick) the same.
     */
    private static void moveMiss(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        try (HxKit.Settings s = base(c)) {
            StringBuilder sb = new StringBuilder();
            for (int pct : new int[]{10, 30, 50, 80}) {
                int[] r = c.onClient(mc -> {
                    Object h = Mod.field(Mod.ROOT + BC, "HUMAN");
                    Mod.call(h, "resetMisses");
                    int miss = 0;
                    int streak = 0;
                    int worst = 0;
                    for (int i = 0; i < 20000; i++) {
                        if ((Boolean) Mod.call(h, "rollMiss", pct)) {
                            miss++;
                            worst = Math.max(worst, ++streak);
                        } else {
                            streak = 0;
                        }
                    }
                    Mod.call(h, "resetMisses");
                    return new int[]{miss, worst};
                });
                double rate = r[0] / 200.0;
                sb.append(String.format(Locale.ROOT, " %d%% -> %.1f%% (longest streak %d)", pct, rate, r[1]));
                c.check(Math.abs(rate - pct) <= 5.0, "Miss Percent " + pct + " rolled " + rate + "% of 20000 kills");
                c.check(pct >= 75 || r[1] <= (pct >= 50 ? 3 : 2), "Miss Percent " + pct + ": " + r[1] + " misses in a row");
            }
            c.note("Miss Percent rolls:" + sb);
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "AuraRotate", true).with(BC_CFG, "MissPercent", 0);
            clearDecoys(c);
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:iron_sword");
            c.onClient(mc -> Mod.staticCall(BC, "resetMissStats"));
            stand(c, AWAY_YAW, 10f);
            Trip zero = trip(c, Mob.FRAGILE, false, 12, null);
            int[] z = c.onClient(mc -> (int[]) Mod.staticCall(BC, "missStats"));
            c.note("at 0: " + java.util.Arrays.toString(z) + " (rolls, planned, early clicks, kills after one); " + fmt(zero));
            c.check(!zero.serverAttacks.isEmpty(), "at 0: the mob was never hit - nothing tested");
            c.check(z[0] == 0 && z[1] == 0 && z[2] == 0, "Miss Percent 0 rolled or clicked: " + java.util.Arrays.toString(z));
            s.with(BC_CFG, "MissPercent", 100);
            int kills = 0;
            for (int run = 0; run < 4; run++) {
                stand(c, AWAY_YAW, 10f);
                int all0 = clientTicks(c, "allClickTicks").size();
                Trip t = trip(c, Mob.FRAGILE, false, 12, null);
                kills += t.serverAttacks.isEmpty() ? 0 : 1;
                c.note("at 100, Aura, run " + run + ": " + fmt(t) + ", clicks " + clientTicks(c, "allClickTicks"));
                c.check(!t.serverAttacks.isEmpty(), "at 100: run " + run + " never hit its mob after the early click");
            }
            int[] m = c.onClient(mc -> (int[]) Mod.staticCall(BC, "missStats"));
            c.note("at 100, Aura: " + java.util.Arrays.toString(m) + " over 4 kills");
            c.check(m[0] == 4 && m[1] == 4, "at 100 the Aura rolled " + m[0] + " kills and planned " + m[1] + " misses for 4 mobs");
            c.check(m[2] == 4, "at 100 the Aura sent " + m[2] + " early clicks for 4 kills");
            c.check(m[3] == m[2] && kills == 4, "an early click was not followed by its kill (" + m[3] + " of " + m[2] + ", mobs hit " + kills + ")");
            // The Trigger Bot alone.
            s.with(BC_CFG, "AuraEnabled", false).with(BC_CFG, "TriggerBotEnabled", true);
            c.onClient(mc -> Mod.staticCall(BC, "resetMissStats"));
            int hit = 0;
            for (int run = 0; run < 3; run++) {
                stand(c, 0f, 0f);
                nextSummonDelay = 3;
                Trip t = trip(c, Mob.FRAGILE, true, 15, null);
                hit += t.serverAttacks.isEmpty() ? 0 : 1;
                c.note("at 100, Trigger Bot, run " + run + ": " + fmt(t));
            }
            int[] g = c.onClient(mc -> (int[]) Mod.staticCall(BC, "missStats"));
            c.note("at 100, Trigger Bot: " + java.util.Arrays.toString(g) + " over 3 kills, mobs hit " + hit);
            c.check(g[0] == 3 && g[2] == 3, "at 100 the Trigger Bot rolled " + g[0] + " and sent " + g[2] + " early clicks for 3 mobs");
            c.check(g[3] == 3 && hit == 3, "a Trigger Bot early click was not followed by its kill (" + g[3] + " of 3, mobs hit " + hit + ")");
        } finally {
            nextSummonDelay = null;
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }

    // ---- bloodcamp-move-1129-b: Wall Corner and Go To Portal When Done ------------------------------------------------
    // killer560, 2026-11-29: "During the part before the kill timer it doesnt need to exactly follow them. it should hide in
    // teh wall corner and run out if it is in there." and "have it get close to the portal like 2-3 blocks away once it
    // finishes and if it is 300 it goes it/stands inside if it isnt there yet."

    private static final String MOVE_TIMER = "bloodcamp.BloodCampMoveTimer";
    /** BloodCampWalk.state() values. */
    private static final int W_IN_CORNER = 2;
    private static final int W_OUT = 3;
    private static final int W_AT_PORTAL = 5;
    private static final int W_IN_PORTAL = 7;
    /** The near corner: 9.4 blocks from the landing spot, a 12 tick walk into the ring. */
    private static final int CORNER_X = -416;
    private static final int CORNER_Z = -410;

    /** Two walls, two high, that make block (x, z) a wall corner with its walls on the (sx, sz) sides. */
    private static void cornerWalls(Session c, int x, int z, int sx, int sz, String block) {
        c.server().command(String.format(Locale.ROOT, "fill %d 151 %d %d 152 %d %s", x + sx, z - 1, x + sx, z + 1, block));
        c.server().command(String.format(Locale.ROOT, "fill %d 151 %d %d 152 %d %s", x - 1, z + sz, x + 1, z + sz, block));
    }

    private static int walkState(Session c) {
        return (Integer) c.onClient(mc -> Mod.staticCall(WALK, "state"));
    }

    /** Waits until the walk is in {@code state}; false after {@code ticks}. */
    private static boolean waitWalk(Session c, int state, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (walkState(c) == state) {
                return true;
            }
            c.ctx().waitTicks(1);
        }
        return false;
    }

    private static void walkReset(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(WALK, "reset");
            Mod.staticCall(WALK, "resetStats");
            return null;
        });
    }

    private static boolean anyMoveKey(Minecraft mc) {
        return mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown()
                || mc.options.keyJump.isDown();
    }

    /**
     * Wall Corner after the kill timer (no greeting in this world: the timer counts as open), the walls on each of the four
     * sides in turn: he walks into the corner picked from the blocks and stands there, leaves it in time for the mob (the Aura
     * clicks it from the ring), and goes back. With the walls between him and the mobs he has to walk round them.
     */
    private static void cornerRotations(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        int[][] sides = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", true).with(BC_CFG, "WallCorner", true).with(BC_CFG, "AuraLookSpeed", 10);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            watcher(c, WATCHER_IN);
            holding(c, SHORTBOW);
            for (int[] side : sides) {
                String name = "walls " + side[0] + "," + side[1];
                cornerWalls(c, CORNER_X, CORNER_Z, side[0], side[1], "minecraft:stone");
                standAt(c, -411.5, -413.5, 90f, 0f);
                walkReset(c);
                boolean in = waitWalk(c, W_IN_CORNER, 200);
                Vec3 at = c.onClient(mc -> mc.player.position());
                double walkedIn = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
                c.check(in, name + ": he never stood in the corner (state " + walkState(c) + ", at " + at + ")");
                c.check(Math.abs(at.x - (CORNER_X + 0.5)) < 0.65 && Math.abs(at.z - (CORNER_Z + 0.5)) < 0.65,
                        name + ": he stands at " + at + ", not in the corner block " + CORNER_X + "," + CORNER_Z);
                c.check(walkedIn > 3.0, name + ": Move Around did not walk him there (" + walkedIn + " blocks pressed)");
                int[] outAt = {-1, 0, -1};
                double[] nearest = {1e9, 1e9};
                int aura0 = intStat(c, "auraAttacks");
                nextSummonDelay = 3; // the mob at its due tick
                Trip t = trip(c, Mob.HURTABLE, false, 30, (tick, mc) -> {
                    int st = (Integer) Mod.staticCall(WALK, "state");
                    if (st == W_OUT && outAt[0] < 0) {
                        outAt[0] = tick;
                        outAt[1] = (Integer) Mod.staticCall(WALK, "cornerTicks");
                    }
                    Vec3 e = endVector();
                    double d = e == null ? 1e9 : Math.hypot(mc.player.getX() - e.x, mc.player.getZ() - e.z);
                    nearest[0] = Math.min(nearest[0], d);
                    if (outAt[2] < 0 && (Integer) Mod.staticCall(BC, "auraAttacks") > aura0) {
                        outAt[2] = tick;
                        nearest[1] = d;
                    }
                });
                int aura = intStat(c, "auraAttacks") - aura0;
                boolean back = waitWalk(c, W_IN_CORNER, 300);
                Vec3 end = c.onClient(mc -> mc.player.position());
                double walked = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
                c.note(String.format(Locale.ROOT, "%s: %.1f blocks into the corner; mob due at tick %.1f, left the corner at tick %d after %d ticks in it, "
                                + "first Aura click at tick %d from %.1f blocks (closest %.1f), %d clicks; back in the corner %s at %.2f,%.2f; %.1f blocks pressed in all; %s",
                        name, walkedIn, t.due, outAt[0], outAt[1], outAt[2], nearest[1], nearest[0], aura, back, end.x, end.z, walked, fmt(t)));
                c.check(t.tracked, name + ": the trip was never tracked - nothing tested");
                c.check(outAt[0] >= 0 && outAt[1] > 0, name + ": he never left the corner for the kill (out at " + outAt[0] + ", corner ticks " + outAt[1] + ")");
                c.check(outAt[0] <= t.due - 15, name + ": he left the corner at tick " + outAt[0] + ", under 15 ticks before the mob was due at " + t.due);
                c.check(aura >= 1 && outAt[2] >= 0, name + ": the Aura never clicked the mob - he was not out in time");
                c.check(outAt[2] <= t.due + 8, name + ": the first click came at tick " + outAt[2] + ", over 8 ticks after the mob was due at " + t.due);
                c.check(nearest[1] <= 8.6, name + ": he clicked from " + nearest[1] + " blocks, outside the ring (8.5)");
                c.check(back && Math.abs(end.x - (CORNER_X + 0.5)) < 0.65 && Math.abs(end.z - (CORNER_Z + 0.5)) < 0.65,
                        name + ": he did not go back into the corner after the kill (state " + walkState(c) + ", at " + end + ")");
                c.check(walked - walkedIn > 4.0, name + ": only " + (walked - walkedIn) + " blocks walked for the way out and back");
                cornerWalls(c, CORNER_X, CORNER_Z, side[0], side[1], "minecraft:air");
            }
        } finally {
            for (int[] side : sides) {
                cornerWalls(c, CORNER_X, CORNER_Z, side[0], side[1], "minecraft:air");
            }
            walkReset(c);
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }

    /**
     * Wall Corner before the kill timer, the part he asked for: after the Watcher's greeting he hides in a corner 16 blocks
     * from the landing spot (too far to be used once the timer is open) and stays there while a mob is already on its way;
     * he walks out so that he is inside the ring when the kill timer opens, and the Aura clicks then, not before.
     */
    private static void cornerKillTimer(Session c) {
        if (!Mod.isCheat()) {
            return;
        }
        int cx = -414;
        int cz = -403;
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", true).with(BC_CFG, "WallCorner", true).with(BC_CFG, "AuraLookSpeed", 10);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            cornerWalls(c, cx, cz, 1, 1, "minecraft:stone");
            watcher(c, WATCHER_IN);
            holding(c, SHORTBOW);
            standAt(c, -413.5, -413.5, 90f, 0f);
            walkReset(c);
            c.ctx().waitTicks(30);
            // The timer open (no greeting) and nothing on its way: a corner this far is not used.
            int idle = walkState(c);
            double far0 = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
            c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
            boolean in = waitWalk(c, W_IN_CORNER, 200);
            Vec3 at = c.onClient(mc -> mc.player.position());
            c.check(idle != W_IN_CORNER && idle != 1 && far0 < 0.5, "with the kill timer open he walked to a corner too far to leave in time (state " + idle + ", " + far0 + " blocks)");
            c.check(in && Math.abs(at.x - (cx + 0.5)) < 0.65 && Math.abs(at.z - (cz + 0.5)) < 0.65,
                    "before the kill timer he did not hide in the corner block " + cx + "," + cz + " (state " + walkState(c) + ", at " + at + ")");
            // The kill timer opens 100 ticks from now; the mob lands before that.
            int opensIn = 120;
            c.onClient(mc -> {
                long elapsed = (Long) Mod.staticCall(MOVE_TIMER, "elapsedSinceGreeting");
                Mod.setField(MOVE_TIMER, "moveAtElapsed", elapsed + opensIn);
                long k = (Long) Mod.staticCall(MOVE_TIMER, "ticksUntilKillOpen", 0);
                Mod.setField(MOVE_TIMER, "moveAtElapsed", elapsed + opensIn + (opensIn - k));
                return null;
            });
            int[] outAt = {-1, -1, -1, -1};
            double[] dist = {1e9, 1e9};
            int aura0 = intStat(c, "auraAttacks");
            nextSummonDelay = 3;
            Trip t = trip(c, Mob.HURTABLE, false, 100, (tick, mc) -> {
                int st = (Integer) Mod.staticCall(WALK, "state");
                long k = (Long) Mod.staticCall(MOVE_TIMER, "ticksUntilKillOpen", 0);
                if (st == W_OUT && outAt[0] < 0) {
                    outAt[0] = tick;
                    outAt[1] = (int) k;
                }
                Vec3 e = endVector();
                double d = e == null ? 1e9 : Math.hypot(mc.player.getX() - e.x, mc.player.getZ() - e.z);
                if (k <= 0 && outAt[3] < 0) {
                    outAt[3] = tick;
                    dist[0] = d;
                }
                if (outAt[2] < 0 && (Integer) Mod.staticCall(BC, "auraAttacks") > aura0) {
                    outAt[2] = tick;
                    dist[1] = d;
                }
            });
            int aura = intStat(c, "auraAttacks") - aura0;
            c.note(String.format(Locale.ROOT, "before the kill timer: hid at %.2f,%.2f; mob due at tick %.1f, kill timer open at tick %d; left the corner at tick %d with %d ticks "
                            + "to the timer; %.1f blocks from the landing when it opened; first Aura click at tick %d from %.1f blocks, %d clicks; %s",
                    at.x, at.z, t.due, outAt[3], outAt[0], outAt[1], dist[0], outAt[2], dist[1], aura, fmt(t)));
            c.check(t.tracked && outAt[3] >= 0, "the trip was never tracked or the kill timer never opened - nothing tested");
            c.check(outAt[0] >= 0, "he never left the corner for the kill timer");
            c.check(outAt[1] <= 75 && outAt[1] >= 15, "he left the corner with " + outAt[1] + " ticks to the kill timer (want the walk plus a margin: 15 to 75)");
            c.check(dist[0] <= 8.6, "he was " + dist[0] + " blocks from the landing when the kill timer opened (ring 8.5)");
            c.check(aura >= 1 && outAt[2] >= outAt[3] - 1, "the Aura clicked at tick " + outAt[2] + ", before the kill timer opened at " + outAt[3] + " (" + aura + " clicks)");
            c.check(outAt[2] <= outAt[3] + 10, "the first click came " + (outAt[2] - outAt[3]) + " ticks after the kill timer opened");
        } finally {
            cornerWalls(c, cx, cz, 1, 1, "minecraft:air");
            c.onClient(mc -> Mod.staticCall(MOVE_TIMER, "reset"));
            walkReset(c);
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }

    /** The portal: an obsidian frame at x -400, z -403..-400 with nether portal blocks at z -402..-401; {@code sill}: its bottom, 150 = level with the floor. */
    private static void portalFrame(Session c, int sill, boolean on) {
        if (!on) {
            // out of the portal before anything else, and back from the nether if the server did send him
            c.server().command("execute in minecraft:overworld run tp @a -414.5 151 -409.5");
        }
        if (on) {
            c.server().command("fill -400 " + sill + " -403 -400 " + (sill + 4) + " -400 minecraft:obsidian");
            c.server().command("fill -400 " + (sill + 1) + " -402 -400 " + (sill + 3) + " -401 minecraft:nether_portal[axis=z]");
        } else {
            c.server().command("fill -400 " + (sill + 1) + " -402 -400 " + (sill + 3) + " -401 minecraft:air");
            c.server().command("fill -400 151 -403 -400 " + (sill + 4) + " -400 minecraft:air");
            c.server().command("fill -400 150 -403 -400 150 -400 minecraft:stone");
        }
    }

    /** Blocks from his feet to the edge of the portal's blocks (x -400..-399, z -402..-400). */
    private static double portalDist(Vec3 p) {
        return Math.hypot(Math.max(Math.max(-400 - p.x, p.x + 399), 0), Math.max(Math.max(-402 - p.z, p.z + 400), 0));
    }

    private static boolean inPortal(Vec3 p) {
        return p.x >= -400 && p.x <= -399 && p.z >= -402 && p.z <= -400;
    }

    /**
     * Go To Portal When Done. Nothing moves before the Watcher's "You may pass". {@code already300} false: at 250 score he
     * walks to 2-3 blocks from the portal and waits (no key held), then the score reads 300 and he walks in and stands
     * inside. True: the score reads 300 when the camp ends and he walks straight in (this portal is a block up: a jump).
     * Adventure mode, so the server's own portal wait (80 ticks) leaves time to take the portal away.
     */
    private static void portalWalk(Session c, boolean already300) {
        if (!Mod.isCheat()) {
            return;
        }
        int sill = already300 ? 151 : 150;
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", true).with(BC_CFG, "GoToPortal", true);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            standAt(c, -414.5, -409.5, 90f, 0f); // off the portal's spot before its blocks are placed
            c.server().command("gamemode adventure @a");
            portalFrame(c, sill, true);
            watcher(c, WATCHER_IN);
            walkReset(c);
            c.onClient(mc -> Mod.staticCall(WALK, "setScoreForTest", already300 ? 300 : 250));
            Vec3 start = c.onClient(mc -> mc.player.position());
            c.ctx().waitTicks(30);
            int before = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
            c.check(before == 0, "it walked before the Watcher said the camp was done (" + before + " key ticks)");
            c.check(portalDist(start) > 8.0, "he starts " + portalDist(start) + " blocks from the portal - nothing to walk");
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            double waitedAt = -1;
            if (!already300) {
                boolean at = waitWalk(c, W_AT_PORTAL, 300);
                c.ctx().waitTicks(10);
                int k0 = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
                Vec3 p0 = c.onClient(mc -> mc.player.position());
                c.ctx().waitTicks(40);
                Vec3 p1 = c.onClient(mc -> mc.player.position());
                int k1 = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
                boolean held = c.onClient(HxBloodCampCases::anyMoveKey);
                waitedAt = portalDist(p1);
                c.check(at, "under 300 score he never came to wait by the portal (state " + walkState(c) + ", " + portalDist(p1) + " blocks from it)");
                c.check(waitedAt >= 1.8 && waitedAt <= 3.1, "under 300 score he waits " + waitedAt + " blocks from the portal (want 2 to 3)");
                c.check(k1 == k0 && !held && p0.distanceTo(p1) < 0.1 && walkState(c) == W_AT_PORTAL,
                        "he did not stand still by the portal (" + (k1 - k0) + " key ticks, key held " + held + ", moved " + p0.distanceTo(p1) + ")");
                c.check(!inPortal(p1), "under 300 score he stands in the portal");
                c.onClient(mc -> Mod.staticCall(WALK, "setScoreForTest", 300));
            }
            boolean in = waitWalk(c, W_IN_PORTAL, 300);
            Vec3 p2 = c.onClient(mc -> mc.player.position());
            c.ctx().waitTicks(10);
            Vec3 p3 = c.onClient(mc -> mc.player.position());
            boolean held = c.onClient(HxBloodCampCases::anyMoveKey);
            portalFrame(c, sill, false);
            double walked = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
            int kt = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
            c.note(String.format(Locale.ROOT, "portal, score %s: started %.1f blocks out%s, inside at %.2f,%.2f,%.2f (10 ticks on %.2f,%.2f); %.1f blocks pressed over %d key ticks",
                    already300 ? "300 from the start" : "250 then 300", portalDist(start), already300 ? "" : String.format(Locale.ROOT, ", waited %.2f blocks from it", waitedAt),
                    p2.x, p2.y, p2.z, p3.x, p3.z, walked, kt));
            c.check(in && inPortal(p2), "at 300 score he did not walk into the portal (state " + walkState(c) + ", at " + p2 + ")");
            c.check(inPortal(p3) && !held, "he did not stay standing inside the portal (at " + p3 + ", key held " + held + ")");
            c.check(!already300 || p2.y > 151.5, "the raised portal: he is at y " + p2.y + ", not up on its sill");
            c.check(walked > 8.0 && kt > 20, "it did not walk him (" + walked + " blocks, " + kt + " key ticks)");
        } finally {
            portalFrame(c, sill, false);
            c.ctx().waitTicks(5); // still adventure: in creative a portal he has just left takes him at once
            c.server().command("gamemode creative @a");
            c.onClient(mc -> {
                Mod.staticCall(WALK, "setScoreForTest", -1);
                Mod.staticCall(MOVE_TIMER, "reset");
                return null;
            });
            walkReset(c);
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.hx().removeStands();
        }
    }

    /**
     * The walk to the portal with his own action in every tick: a right click, an attack on a mob kept in his crosshair, a
     * hotbar swap, and container clicks (a screen open holds the walk; it goes on when the screen closes). Two steps of the
     * walk: to the waiting spot at 250 score, then in at 300. The walk's packet is his position packet while a key of its is down.
     */
    private static void samePortal(Session c, dev.testkit.gametest.SameTick.Act act) {
        if (!Mod.isCheat()) {
            return;
        }
        dev.testkit.gametest.SameTick st = null;
        boolean attack = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        boolean click = act == dev.testkit.gametest.SameTick.Act.CLICK;
        try (HxKit.Settings s = base(c)) {
            s.with(BC_CFG, "AuraEnabled", true).with(BC_CFG, "MoveAround", true).with(BC_CFG, "GoToPortal", true);
            c.server().command(WALK_PLATFORM + "minecraft:stone replace minecraft:air");
            standAt(c, -418.5, -409.5, -90f, 0f); // off the portal's spot before its blocks are placed
            c.server().command("gamemode adventure @a");
            portalFrame(c, 150, true);
            c.server().command("item replace entity @a hotbar.5 with stick");
            watcher(c, WATCHER_IN);
            holding(c, "minecraft:blaze_rod");
            walkReset(c);
            c.onClient(mc -> Mod.staticCall(WALK, "setScoreForTest", 250));
            if (attack) {
                c.server().command("summon zombie -416.9 151 -409.5 {Tags:[\"bc1015\",\"bcz\"],NoAI:1b,NoGravity:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
                        + "active_effects:[{id:\"minecraft:invisibility\",duration:99999,show_particles:0b}]}");
            }
            c.ctx().waitTicks(5);
            st = c.onClient(mc -> dev.testkit.gametest.SameTick.start(act, attack ? 2 : 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket m && m.hasPosition() && anyMoveKey(mc), 0, 5));
            c.hx().chat("[BOSS] The Watcher: You have proven yourself. You may pass.");
            int atFor = 0;
            int waitedAt = -1;
            int inAt = -1;
            double waitDist = -1;
            for (int i = 0; i < 500 && (inAt < 0 || i < inAt + 6); i++) {
                final int tick = i;
                if (attack) {
                    c.server().command("execute as @p at @s anchored eyes positioned ^ ^ ^1.6 run tp @e[tag=bcz,limit=1] ~ ~-1 ~");
                }
                if (click) {
                    c.onClient(mc -> {
                        if (tick == 0) {
                            dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        } else if (tick == 30) {
                            mc.player.closeContainer();
                        }
                        return null;
                    });
                }
                int state = walkState(c);
                if (state == W_AT_PORTAL && waitedAt < 0 && ++atFor >= 10) {
                    waitedAt = i;
                    waitDist = portalDist(c.onClient(mc -> mc.player.position()));
                    c.onClient(mc -> Mod.staticCall(WALK, "setScoreForTest", 300)); // the second step
                }
                if (state == W_IN_PORTAL && inAt < 0) {
                    inAt = i;
                }
                c.ctx().waitTicks(1);
            }
            Vec3 end = c.onClient(mc -> mc.player.position());
            portalFrame(c, 150, false);
            dev.testkit.gametest.SameTick done = st;
            st = null;
            c.onClient(mc -> {
                done.close();
                return null;
            });
            double walked = (Double) c.onClient(mc -> Mod.staticCall(WALK, "travelled"));
            int kt = (Integer) c.onClient(mc -> Mod.staticCall(WALK, "keyTicks"));
            c.note(String.format(Locale.ROOT, "portal walk %s: waited from tick %d at %.2f blocks, inside at tick %d (%.2f,%.2f); %.1f blocks over %d key ticks; %s",
                    act, waitedAt, waitDist, inAt, end.x, end.z, walked, kt, done.report()));
            c.check(waitedAt >= 0 && waitDist >= 1.8 && waitDist <= 3.1, act + ": he never waited 2 to 3 blocks from the portal (" + waitDist + ") - nothing tested");
            c.check(inAt >= 0 && inPortal(end), act + ": he never walked into the portal at 300 (at " + end + ") - nothing tested");
            c.check(walked > 8.0 && kt > 20, act + ": it did not walk him (" + walked + " blocks, " + kt + " key ticks) - nothing tested");
            c.check(done.done() > 0, act + ": his action never went in (nothing tested)");
            c.check(done.featureWindows() >= 20, act + ": only " + done.featureWindows() + " server ticks carried the walk's position packet");
            if (click) {
                c.check(done.playerWindows() > 0, "CLICK: his container clicks never reached the wire");
            } else {
                String why = done.verdict("Blood Camp portal walk " + act, false);
                c.check(why == null, why);
            }
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick left = st;
                c.onClient(mc -> {
                    left.close();
                    return null;
                });
            }
            portalFrame(c, 150, false);
            c.ctx().waitTicks(5); // still adventure: in creative a portal he has just left takes him at once
            c.server().command("gamemode creative @a");
            c.server().command("kill @e[tag=bc1015]");
            c.onClient(mc -> {
                if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                dev.testkit.compat.McCompat.setScreen(mc, null);
                Mod.staticCall(WALK, "setScoreForTest", -1);
                Mod.staticCall(MOVE_TIMER, "reset");
                return null;
            });
            walkReset(c);
            c.server().command(WALK_PLATFORM + "minecraft:air replace minecraft:stone");
            c.server().command("clear @a");
            c.hx().removeStands();
        }
    }
}
