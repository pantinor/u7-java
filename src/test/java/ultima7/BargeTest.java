package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

public class BargeTest {
    private GameData game;
    private UsecodeWorld world;
    private WorldCollision map;
    private UsecodeScheduler scripts;
    private NpcSimulation sim;
    private ObjectEntry avatar;
    private final List<String> messages = new ArrayList<>();

    private ObjectEntry at(int shape, int tx, int ty) {
        return map.chunkAt(tx / 16, ty / 16).objects.stream()
                .filter(o -> o.shapeIndex == shape && x(o) == tx && y(o) == ty).findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + shape + " at " + tx + "," + ty));
    }

    private void use(ObjectEntry part) {
        var session = scripts.interact(part);
        while (session.waiting() == Usecode.Wait.TEXT) session.advance();
        messages.addAll(session.transcript());
        assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
    }

    private void run(int seconds) {
        for (int i = 0; i < seconds * 20; i++) sim.act(.05f);
    }

    private void deed(int quality) {
        var item = world.inventoryFor(avatar).create(797, quality, 0);
        item.owner = avatar;
        avatar.contents.add(item);
    }

    @Test public void originalVehicles() throws Exception {
        GdxNativesLoader.load();
        var graphics = Gdx.graphics;
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            game = GameDataLoader.newGame(Path.of(TestGameData.directory()));
            game.flags[0x3b] = 1;
            map = new WorldCollision(game.regions, game.records);
            world = new UsecodeWorld(game.regions, game.records);
            sim = new NpcSimulation(map, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), world);
            scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags, world, map,
                    (actor, session) -> messages.add(session.waiting() + " " + session.error()), messages::add);
            avatar = world.actor(-356);
            for (var member : world.partyMembers()) if (member != avatar) world.setFlag(member, 6, false);
            ship();
            cart();
            carpet();
            ferry();
            shoreline();
        } finally {
            if (game != null) game.dispose();
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
        }
    }

    private String state(ObjectEntry b) {
        return messages + " Avatar " + x(avatar) + "," + y(avatar) + "," + avatar.tz
                + " frame " + avatar.frameIndex + " barge " + x(b) + "," + y(b) + "," + b.tz;
    }

    private void ship() {
        var ship = at(961, 988, 1484);
        var sails = at(251, 987, 1472);
        var plank = at(781, 988, 1475);
        assertEquals(ship.bargeWidth, 6);
        assertEquals(ship.bargeHeight, 22);
        assertSame(world.barges.under(sails), ship);
        new ActorMotion(map, avatar).move(986, 1475, 1);
        use(sails);
        assertFalse(world.barges.driving());
        // Walk along the already lowered west gangplank using the same order as Board ship.
        assertTrue(new ActorMotion(map, avatar).move(980, 1474, 1));
        var board = world.barges.shipControl();
        assertEquals(board.shapeIndex, 150);
        var pilot = new CombatControls(world, sim, new PlayerMovement(map, 4, avatar), map, messages::add);
        assertTrue(world.barges.walkAboard(board, pilot));
        for (int n = 0; n < 16 && pilot.order(avatar) != null; n++) pilot.stepAvatar();
        assertSame(world.barges.under(avatar), ship, state(ship));
        assertEquals(world.barges.shipControl().shapeIndex, 251);
        use(plank);
        assertEquals(plank.shapeIndex, 150, state(ship));
        var iolo = world.actor(-1);
        world.setFlag(iolo, 6, true);
        world.intrinsic(0x3e, new Object[]{iolo, List.of(985, 1474, 1)}, avatar);
        assertEquals(x(plank), 991);
        int lift = 1;
        for (int tx = 988; tx <= 991; tx++) {
            lift = map.findWalkingLift(tx, 1474, lift, 4, avatar);
            assertTrue(lift > 0, "Gangplank at " + tx);
        }
        deed(sails.quality);
        use(sails);
        run(8);
        assertTrue(world.barges.driving(), state(ship) + " Iolo " + x(iolo) + " " + y(iolo) + " " + iolo.frameIndex);
        int passengerY = y(iolo);
        assertEquals(plank.shapeIndex, 781);
        // One dry tile anywhere along the bow blocks the entire load.
        var edge = map.chunkAt(985 / 16, 1462 / 16).shapes[1462 % 16];
        var water = edge[985 % 16];
        edge[985 % 16] = new GameData.Shape(57, 0);
        assertFalse(world.barges.steer(Direction.NORTH));
        assertEquals(y(ship), 1484);
        assertEquals(y(iolo), passengerY);
        edge[985 % 16] = water;
        var cargo = world.inventoryFor(avatar).create(377, 1, 0);
        assertTrue(scripts.place(cargo, 985, 1475, 1));
        var movement = new PlayerMovement(map, 4, avatar);
        var controls = new CombatControls(world, sim, movement, map, messages::add);
        controls.move(x(ship) - 3, y(ship) - 12);
        assertTrue(controls.stepAvatar(), state(ship));
        assertFalse(controls.stepAvatar());
        assertEquals(y(iolo), passengerY - 1);
        assertEquals(y(cargo), 1474);
        assertEquals(y(ship), 1483);
        assertEquals(y(sails), 1471);
        ocean(ship, iolo, controls);
        use(sails);
        assertFalse(world.barges.driving());
        world.setFlag(iolo, 6, false);
    }

    private ObjectEntry encounter(int shape, int tx, int ty) {
        return world.actors().stream().filter(o -> o.shapeIndex == shape && o.npc.spawnEgg != null
                && x(o.npc.spawnEgg) == tx && y(o.npc.spawnEgg) == ty).findFirst().orElseThrow();
    }

    private ObjectEntry equip(ObjectEntry actor, int id, int quality) {
        var inventory = world.inventoryFor(actor);
        var item = inventory.create(id, quality, 0);
        item.owner = actor;
        actor.contents.add(item);
        assertNull(inventory.ready(item, Equipment.Slot.HAND));
        return item;
    }

    private void ocean(ObjectEntry ship, ObjectEntry iolo, CombatControls controls) {
        // 100% sea serpent egg. Only the hull anchor has crossed the cache boundary.
        assertTrue(world.barges.move(ship, 209 - x(ship), 2066 - y(ship), 0, true));
        assertTrue(x(avatar) < 209, state(ship));
        sim.act(.05f);
        var serpent = encounter(525, 241, 2066);
        assertEquals(serpent.tz, 0);
        assertEquals(world.combatStats(serpent, 6).reach, 7);
        assertEquals(world.combatStats(serpent, 6).shot.sprite, 856);
        assertEquals(game.records.get(536).monster.reach, 5);
        assertEquals(game.records.get(492).monster.reach, 3);
        assertEquals(map.findWalkingLift(x(ship) - 3, y(ship) - 10, 0, 5, serpent), -1);
        assertEquals(map.findWalkingLift(220, 2066, 0, 4, avatar), -1);
        assertEquals(map.findWalkingLift(220, 2066, 0, 5, serpent), 0);

        boost(serpent, 1, 30);
        int avatarFrame = avatar.frameIndex, ioloFrame = iolo.frameIndex;
        equip(iolo, 630, 20);
        equip(avatar, 630, 20);
        assertTrue(world.barges.move(ship, 235 - x(ship), y(serpent) - y(avatar), 0, true));
        assertTrue(world.onDeck(avatar));
        boolean incoming = false, avatarShot = false, ioloShot = false, steered = false;
        for (int i = 0; i < 100 && !(incoming && avatarShot && ioloShot && steered); i++) {
            sim.act(.05f);
            for (Projectile p : takeShots()) {
                if (p.actor == serpent && (p.target == avatar || p.target == iolo)) incoming = true;
                if (p.target == serpent && p.actor == avatar) avatarShot = true;
                if (p.target == serpent && p.actor == iolo) ioloShot = true;
            }
            if (!steered && sim.combat.attacking(avatar)) {
                controls.move(x(ship) - 3, y(ship) - 12);
                steered = controls.stepAvatar();
            }
            assertEquals(avatar.frameIndex, avatarFrame, state(ship));
            assertEquals(iolo.frameIndex, ioloFrame, state(ship));
        }
        assertTrue(incoming && avatarShot && ioloShot && steered,
                state(ship) + " incoming " + incoming + " Avatar " + avatarShot + " Iolo " + ioloShot + " steering " + steered);
        assertTrue(world.barges.driving());
        assertSame(world.barges.under(iolo), ship);
        castAtSea(ship, serpent, iolo, controls);
        // The hull cannot push a solid sea monster. The Avatar can strike across the rail.
        assertFalse(world.barges.move(ship, x(serpent) - 3 - x(ship), 0, 0, false));
        assertTrue(world.barges.move(ship, x(serpent) - 4 - x(ship), 0, 0, false));
        equip(avatar, 547, 0);
        assertNull(world.combatStats(avatar, 5).shot);
        for (int i = 0; i < 80 && !sim.combat.attacking(avatar); i++) {
            sim.act(.05f);
            takeShots();
        }
        assertTrue(sim.combat.attacking(avatar), state(ship));
        assertEquals(avatar.frameIndex, avatarFrame);
        world.remove(serpent);
        controls.reset();
        assertTrue(world.barges.move(ship, 988 - x(ship), 1483 - y(ship), 0, true));
        run(1);
    }

    // Trace flight to its target without random damage ending the next round early.
    private List<Projectile> takeShots() {
        var shots = List.copyOf(sim.combat.projectiles);
        sim.combat.projectiles.clear();
        for (var shot : shots) {
            while (!shot.advance(.05, map)) {}
            assertFalse(shot.blocked);
            assertTrue(shot.near(map, shot.target, 2));
        }
        return shots;
    }

    private void boost(ObjectEntry actor, int stat, int amount) {
        world.intrinsic(0x21, new Object[]{actor, stat, amount}, avatar);
    }

    private void castAtSea(ObjectEntry ship, ObjectEntry serpent, ObjectEntry iolo, CombatControls controls) {
        for (var actor : List.of(avatar, iolo)) {
            sim.combat.interrupt(actor);
            var book = equip(actor, Spellbook.SHAPE, 0);
            book.spellbook.learn(SpellCatalog.FIRE_BLAST);
            book.spellbook.bookmark = SpellCatalog.FIRE_BLAST;
            boost(actor, 8, 3200);
            boost(actor, 6, 20);
            boost(actor, 5, 12);
            var inventory = world.inventoryFor(actor);
            for (int i = 0; i < 8; i++) assertTrue(inventory.add(actor, 2, 842, 0, i));
            assertTrue(world.combatBook(actor).readyForCombat());
        }
        assertTrue(world.barges.move(ship, 0, y(serpent) - y(avatar) - 3, 0, true));
        boolean steered = false, first = false, second = false;
        for (int i = 0; i < 100 && !(first && second && steered); i++) {
            sim.act(.05f);
            if (!steered && scripts.casting(avatar)) {
                controls.move(x(ship) - 3, y(ship) - 12);
                steered = controls.stepAvatar();
            }
            for (var p : takeShots()) {
                if (p.target != serpent || p.shot.weapon.num != 856) continue;
                first |= p.actor == avatar;
                second |= p.actor == iolo;
            }
            assertEquals(avatar.frameIndex & 15, 10, state(ship));
            assertEquals(iolo.frameIndex & 15, 10, state(ship));
        }
        assertTrue(first && second && steered, state(ship) + " casting " + first + " " + second + " steering " + steered);
    }

    private void cart() {
        var cart = at(961, 907, 1567);
        var horse = at(796, 907, 1555);
        world.intrinsic(0x3e, new Object[]{avatar, List.of(904, 1564, 2)}, avatar);
        deed(horse.quality);
        use(horse);
        run(8);
        assertTrue(world.barges.driving(), state(cart));
        var road = map.chunkAt(904 / 16, 1551 / 16).shapes[1551 % 16];
        var ground = road[904 % 16];
        road[904 % 16] = new GameData.Shape(19, 0);
        assertFalse(world.barges.steer(Direction.NORTH));
        road[904 % 16] = ground;
        var obstruction = world.inventoryFor(avatar).create(292, 0, 0);
        assertTrue(scripts.place(obstruction, 904, 1551, 0));
        assertFalse(world.barges.steer(Direction.NORTH));
        assertEquals(y(horse), 1555);
        Inventory.detach(obstruction);
        assertTrue(world.barges.steer(Direction.NORTH), state(cart));
        assertEquals(y(horse), 1554);
        assertEquals(horse.frameIndex, 4);
        use(horse);
        assertFalse(world.barges.driving());
    }

    private void shoreline() {
        // The original tentacle egg is east of the shore. It must swim into reach.
        sim.controls.reset();
        sim.controls = null; // Isolate enemy pursuit from the Avatar's own attacks.
        assertTrue(new ActorMotion(map, avatar).move(823, 2597, 0));
        sim.act(.05f);
        var tentacles = encounter(536, 835, 2599);
        assertEquals(world.combatStats(tentacles).reach, 5);
        assertEquals(map.findWalkingLift(823, 2597, 0, 4, avatar), 0);
        assertEquals(map.findWalkingLift(823, 2597, 0, 5, tentacles), -1);
        assertFalse(sim.combat.inReach(map, tentacles, avatar));
        for (int i = 0; i < 120 && !sim.combat.attacking(tentacles); i++) sim.act(.05f);
        assertTrue(sim.combat.attacking(tentacles), "Tentacles at " + x(tentacles) + "," + y(tentacles));
        assertTrue(CombatAI.distance(tentacles, avatar) > 1);
        assertEquals(tentacles.tz, 0);
    }

    private void ferry() {
        var ferry = at(961, 511, 1627);
        var ferryman = at(155, 504, 1622);
        world.intrinsic(0x3e, new Object[]{avatar, List.of(506, 1624, 1)}, avatar);
        world.intrinsic(0x89, new Object[]{ferryman, 20}, avatar);
        assertSame(world.intrinsic(0x88, new Object[]{avatar, 20}, avatar), ferryman);
        world.queue(ferry, 1564, Usecode.DOUBLE_CLICK);
        run(6);
        assertEquals(Math.abs(x(ferry) - 511), 48, state(ferry));
        assertEquals(x(ferryman), x(ferry) - 7);
        assertEquals(x(avatar), x(ferry) - 5);
        assertFalse(world.barges.driving());
    }

    private void carpet() throws Exception {
        var carpet = at(961, 630, 1052);
        var rug = at(840, 625, 1050);
        // Boarding can be interrupted after the passengers get their seats.
        var spark = world.actor(-2);
        world.setFlag(spark, 6, true);
        world.intrinsic(0x3e, new Object[]{avatar, List.of(635, 1046, 0)}, avatar);
        world.intrinsic(0x3e, new Object[]{spark, List.of(630, 1051, 1)}, avatar);
        var chair = map.chunkAt(625 / 16, 1050 / 16).objects.stream()
                .filter(o -> o.shapeIndex == 292 && world.barges.under(o) == carpet).findFirst().orElseThrow();
        sim.sitDown(spark, chair);
        assertEquals(sim.scheduleType(spark), NpcSimulation.SIT);
        sim.act(.05f);
        assertEquals(sim.scheduleType(spark), NpcSimulation.FOLLOW);
        assertNull(sim.state(spark).furniture);
        assertTrue(sim.teleportToCarpet());
        assertTrue(world.barges.aboard());
        assertFalse(world.barges.driving());
        assertEquals(sim.scheduleType(avatar), NpcSimulation.SIT);
        assertEquals(sim.scheduleType(spark), NpcSimulation.SIT);
        assertTrue(x(avatar) != x(spark) || y(avatar) != y(spark));
        use(rug);
        run(9);
        assertTrue(world.barges.driving(), state(carpet));
        assertEquals(carpet.tz, 10, state(carpet));
        assertEquals(avatar.tz, 11);
        var below = map.chunkAt(625 / 16, 1050 / 16).shapes[1050 % 16];
        var grass = below[625 % 16];
        below[625 % 16] = new GameData.Shape(19, 0);
        assertFalse(world.barges.canLand(carpet));
        use(rug);
        assertTrue(world.barges.driving());
        below[625 % 16] = grass;
        assertTrue(world.barges.canLand(carpet));
        var movement = new PlayerMovement(map, 4, avatar);
        var controls = new CombatControls(world, sim, movement, map, messages::add);
        movement.press(Direction.EAST);
        assertTrue(controls.stepAvatar());
        movement.release(Direction.EAST);
        assertEquals(x(rug), 626);
        assertTrue(world.barges.face(carpet, 4));
        assertEquals(carpet.bargeWidth, 6);
        assertEquals(carpet.bargeHeight, 12);
        assertSame(world.barges.under(avatar), carpet);
        assertTrue(world.barges.face(carpet, 2));
        assertEquals(x(rug), 626);
        assertEquals(y(rug), 1050);
        var file = java.nio.file.Files.createTempFile("flying-carpet", ".u7save");
        SaveGame save;
        try {
            SaveGame.capture(game, world, sim, scripts, "Flying", null).write(file);
            save = SaveGame.read(file);
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
        GameData copy = GameDataLoader.savedGame(game.staticDir, save);
        try {
            var next = new UsecodeWorld(copy.regions, copy.records);
            var collision = new WorldCollision(copy.regions, copy.records);
            var clock = new NpcSimulation(collision, NpcSchedules.load(copy.staticDir.resolve("SCHEDULE.DAT")), next);
            var resumed = new UsecodeScheduler(new Usecode(copy.staticDir.resolve("USECODE")), copy.flags, next,
                    collision, (a, session) -> fail(), messages::add);
            save.restore(next, clock, resumed);
            assertEquals(clock.scheduleType(next.actor(-2)), NpcSimulation.SIT);
            assertTrue(next.barges.driving());
            assertEquals(next.barges.vehicle().tz, 10);
            assertEquals(next.barges.vehicle().bargeWidth, 12);
            assertTrue(next.barges.steer(Direction.EAST));
            assertTrue(next.barges.face(next.barges.vehicle(), 4));
            int[] destination = clock.carpetDestination();
            assertTrue(clock.teleportToCarpet());
            var pilot = next.actor(-356);
            assertEquals(new int[]{x(pilot), y(pilot), pilot.tz}, destination);
            assertEquals(pilot.tz, 11);
            clock.act(.05f);
            assertTrue(next.barges.driving());
            assertTrue(next.barges.aboard());
            assertEquals(clock.scheduleType(pilot), NpcSimulation.SIT);
            assertEquals(clock.scheduleType(next.actor(-2)), NpcSimulation.SIT);
        } finally {
            copy.dispose();
        }
        assertTrue(world.barges.steer(Direction.WEST));
        use(rug);
        run(5);
        assertEquals(carpet.tz, 0, state(carpet));
        assertFalse(world.barges.driving());
        world.setFlag(spark, 6, false);
    }
}
