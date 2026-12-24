package ultima7;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.CombatMagicTest.Scene;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes.ShapeClass;

public class WorldMagicTest {
    private static void advance(Scene s, int from) {
        for (int i = 1; i <= 40; i++) s.scripts.update((from + i) * .12, 12);
        for (String message : s.messages) {
            assertFalse(message.contains("failed") || message.contains("implemented") || message.contains("Exception"), message);
        }
    }

    private static ObjectEntry item(Scene s, int id) {
        var shape = s.f.data.shape(id, false, false, 1, 1, 1);
        shape.frames = s.f.data.records.get(100).frames;
        return s.inventory.create(id, 0, 0);
    }

    @Test public void markAndRecallCarriedStone() throws Exception {
        try (Scene s = new Scene(34, 30)) {
            var f = s.f;
            ObjectEntry stone = item(s, 330);
            assertTrue(s.inventory.transfer(stone, f.avatar));
            s.book.spellbook.learn(36);
            assertNotNull(s.magic.cast(36, stone));
            assertEquals(s.mana(), 30);
            assertNull(s.magic.cast(34, stone));
            advance(s, 0);
            assertNotEquals(stone.stoneDestination, 0, s.messages.toString());
            assertTrue(s.scripts.relocate(f.avatar, 11, 10, 0, false));
            assertNull(s.magic.cast(36, stone));
            advance(s, 40);
            assertEquals(ActorMotion.x(f.avatar), 8, s.messages.toString());
            assertEquals(ActorMotion.y(f.avatar), 8);
        }
    }

    @DataProvider public Object[][] changes() {
        return new Object[][]{{17, 722, 556}, {17, 723, 417}, {56, 915, 645}};
    }

    @Test(dataProvider = "changes")
    public void transmuteStacks(int spell, int before, int after) throws Exception {
        try (Scene s = new Scene(spell, 30)) {
            var stack = item(s, before);
            item(s, after);
            s.inventory.record(stack).tfa[1] = ShapeClass.QUANTITY.id;
            s.f.data.records.get(after).tfa[1] = ShapeClass.QUANTITY.id;
            assertTrue(s.inventory.setQuantity(stack, 4));
            assertTrue(s.inventory.transfer(stack, s.f.avatar));
            assertNull(s.magic.cast(spell, stack));
            advance(s, 0);
            assertEquals(stack.shapeIndex, after, s.messages.toString());
            assertEquals(s.inventory.quantity(stack), spell == 56 ? 40 : 4);
        }
    }

    @Test public void areaSpellsUseOriginalScriptsAndChargeOnce() throws Exception {
        for (int spell : new int[]{42, 43, 46, 50, 51, 52, 53, 54, 55, 58, 59, 60, 70, 71}) {
            try (Scene s = new Scene(spell, 30)) {
                for (int id : new int[]{78, 287, 399, 621, 768, 895, 900, 902}) item(s, id);
                Equipment.load(GameDataLoader.STATIC_DIR, s.f.data.records);
                String name = SpellCatalog.NAMES[spell];
                ObjectEntry field = item(s, 895);
                if (spell == 42) assertTrue(s.scripts.place(field, 10, 10, 0));
                String error = SpellCatalog.tileTarget(spell) ? s.magic.castAt(spell, 10, 10, 0)
                        : s.magic.cast(spell, spell == 42 ? field : null);
                assertNull(error, name);
                if (spell == SpellCatalog.FIRE_RING) {
                    // Each marker turns to fire after 1–12 ticks. Each flame lasts 31–35 ticks.
                    for (int tick = 1; tick <= 15; tick++) s.scripts.update(tick * .12, 12);
                    var objects = s.f.data.chunk(10, 10).objects;
                    assertEquals(objects.stream().filter(o -> o.shapeIndex == 895).count(), 12L);
                    advance(s, 15);
                    assertFalse(objects.stream().anyMatch(o -> o.shapeIndex == 895));
                } else {
                    advance(s, 0);
                }
                assertEquals(s.mana(), 30 - spell / 8, name);
                if (spell == 42) assertNull(field.currentChunk);
                if (spell == 43 || spell == 60 || spell == 70) {
                    assertFalse(s.f.sim.combat.projectiles.isEmpty(), name);
                }
                int shape = spell == 46 ? 895 : spell == 53 ? 900 : spell == 54 ? 902 : spell == 59 ? 768 : 0;
                if (shape != 0) {
                    assertTrue(s.f.data.chunk(10, 10).objects.stream().anyMatch(o -> o.shapeIndex == shape), name);
                }
                if (spell == 52) assertEquals(s.flags[749], 1);
                if (spell == 55) assertTrue(s.f.sim.scriptedCombat.quake > 0);
                if (spell == 71) {
                    assertEquals(s.f.world.stoppedSeconds, 25.0);
                    double before = s.f.sim.elapsedSeconds();
                    s.f.sim.act(.25f);
                    assertEquals(s.f.sim.elapsedSeconds(), before);
                    assertEquals(s.f.world.stoppedSeconds, 24.75);
                }
            }
        }
    }

    @Test public void deathBeforeResurrectionIsAvailableRequestsRestart() throws Exception {
        try (Scene s = new Scene(0, 30)) {
            s.f.world.applyCombatDamage(s.f.avatar, 1000);
            assertTrue(s.f.world.recovering);
            for (int i = 0; i < 10 && s.f.world.recovering; i++) s.f.sim.act(.15f);
            assertEquals(s.f.world.outcome, UsecodeWorld.Outcome.RESTART, s.messages.toString());
        }
    }

    @Test public void areaWeaponsReuseImpactTarget() throws Exception {
        for (int spell : new int[]{43, 50, 58}) {
            try (Scene s = new Scene(spell, 30)) {
                for (int id : new int[]{78, 621, 895}) item(s, id);
                Equipment.load(GameDataLoader.STATIC_DIR, s.f.data.records);
                s.f.world.weaponHit(s.f.avatar, s.f.npc, SpellCatalog.BASE + spell);
                advance(s, 0);
                assertEquals(s.mana(), 30);
                assertFalse(s.messages.isEmpty(), SpellCatalog.NAMES[spell]);
            }
        }
    }

    @Test public void worldViews() throws Exception {
        for (int spell : new int[]{23, 29}) {
            try (Scene s = new Scene(spell, 30)) {
                int[] calls = {0};
                s.scripts.wizardEye = ticks -> calls[0] += ticks;
                s.scripts.displayMap = () -> calls[0]++;
                assertNull(s.magic.cast(spell, null));
                advance(s, 0);
                assertEquals(calls[0], spell == 23 ? 45 : 1);
            }
        }
    }

    @Test public void lethalSpells() throws Exception {
        for (int spell : new int[]{64, 66}) {
            try (Scene s = new Scene(spell, 30)) {
                assertNull(s.magic.cast(spell, null));
                advance(s, 0);
                assertTrue(s.f.world.isDead(s.f.npc), s.messages.toString());
                assertFalse(s.f.world.isDead(s.f.avatar));
            }
        }
    }

    @Test public void unlockMagic() throws Exception {
        try (Scene s = new Scene(39, 30)) {
            var door = item(s, 270);
            door.frameIndex = 3;
            assertTrue(s.scripts.place(door, 10, 9, 0));
            assertNull(s.magic.cast(39, door));
            advance(s, 0);
            assertEquals(door.frameIndex, 0, s.messages.toString());
        }
    }

    @Test public void summonAndCloneAreFriendly() throws Exception {
        for (int spell : new int[]{26, 32, 49, 69}) {
            try (Scene s = new Scene(spell, 30)) {
                var f = s.f;
                byte[] tfa = java.nio.file.Files.readAllBytes(GameDataLoader.STATIC_DIR.resolve("TFA.DAT"));
                for (int i = 1; i < 1024; i++) {
                    if (i < f.data.records.size() && f.data.records.get(i) != null) continue;
                    int kind = tfa[3*i+1] & 15;
                    var shape = f.data.shape(i, kind == ShapeClass.MONSTER.id || kind == ShapeClass.HUMAN.id, false, 1, 1, 1);
                    shape.tfa[1] = kind;
                    shape.frames = f.data.records.get(100).frames;
                }
                MonsterData.load(GameDataLoader.STATIC_DIR.resolve("MONSTERS.DAT"), f.data.records);
                f.npc.shapeIndex = 505;
                if (spell == 69) {
                    // BG randomly subtracts from the selected group size, sometimes summoning zero.
                    // Exercise the delayed callback with a deterministic nonempty group.
                    var code = new Usecode(GameDataLoader.STATIC_DIR.resolve("USECODE"));
                    var result = code.start(SpellCatalog.BASE + spell, f.avatar, Usecode.INTERNAL, s.flags,
                            (id, args, caller) -> id == 0x10 ? 1 : f.world.intrinsic(id, args, caller));
                    assertEquals(result.waiting(), Usecode.Wait.DONE, result.error());
                } else {
                    assertNull(s.magic.cast(spell, spell == 49 ? f.npc : null));
                }
                advance(s, 0);
                var ally = f.world.actor(-MonsterSpawner.FIRST_ID);
                assertNotNull(ally, "spell " + spell + s.messages);
                assertEquals(f.world.combatAlignment(ally), CombatAI.GOOD);
                if (spell == 49) assertEquals(ally.shapeIndex, 505);
            }
        }
    }

    @Test public void environmentalEffects() throws Exception {
        for (int spell : new int[]{1, 3, 5, 7, 38, 41}) {
            try (Scene s = new Scene(spell, 30)) {
                var f = s.f;
                int[] sprite = {-1};
                f.world.spriteEffect = (obj, args) -> sprite[0] = Usecode.integer(args[0]);
                f.world.intrinsic(0x21, new Object[]{f.npc, 2, 12}, f.avatar);
                if (spell == 5) {
                    s.flags[0x3d] = 1; // BG enables Help after obtaining the Trinsic password.
                    f.world.setFlag(f.avatar, StatusEffects.POISON, true);
                }
                assertNull(s.magic.cast(spell, null));
                advance(s, 0);
                if (spell == 1) assertTrue(f.world.weather.type() > 0);
                if (spell == 3) assertEquals(sprite[0], 12);
                if (spell == 5) assertEquals(f.world.rawFlags(f.avatar) & (1L << StatusEffects.POISON), 0L);
                if (spell == 38) assertEquals(s.flags[0x1b2], 1);
                if (spell == 41) {
                    assertEquals(f.sim.scheduleType(f.npc), NpcSimulation.DANCE);
                    s.scripts.update(12, 12);
                    s.scripts.update(13, 12);
                    assertNotEquals(f.sim.scheduleType(f.npc), NpcSimulation.DANCE);
                }
            }
        }
    }

    private ObjectEntry place(Scene s, int id) {
        item(s, id);
        ObjectEntry o = (ObjectEntry) s.f.world.intrinsic(0x24, new Object[]{id}, s.f.avatar);
        assertEquals(s.f.world.intrinsic(0x26, new Object[]{java.util.List.of(10, 9, 0)}, s.f.avatar), 1);
        return o;
    }

    @Test public void detectAndDestroyTrap() throws Exception {
        try (Scene s = new Scene(10, 30)) {
            var trap = place(s, 200);
            int[] sprite = {-1};
            s.f.world.spriteEffect = (obj, args) -> sprite[0] = Usecode.integer(args[0]);
            assertNull(s.magic.cast(10, null));
            advance(s, 0);
            assertEquals(sprite[0], 16);
            s.book.spellbook.learn(16);
            assertNull(s.magic.castAt(16, 10, 9, 0));
            advance(s, 40);
            assertNull(trap.currentChunk);
        }
    }

    @Test public void igniteAndDouse() throws Exception {
        for (int spell : new int[]{6, 2, 12, 11, 22}) {
            try (Scene s = new Scene(spell, 30)) {
                boolean light = spell == 6 || spell == 12 || spell == 22;
                item(s, light ? 435 : 481);
                var target = place(s, light ? 481 : 435);
                assertNull(s.magic.cast(spell, SpellCatalog.worldTarget(spell) ? target : null));
                advance(s, 0);
                for (int i = 0; i < 30; i++) s.f.sim.combat.animate(.1, s.f.sim, s.f.data.collision);
                advance(s, 40);
                assertEquals(target.shapeIndex, light ? 435 : 481, "spell " + spell + s.messages);
            }
        }
    }

    @Test public void igniteDetonatesPowderKegOnImpactEvenWithLowStrength() throws Exception {
        try (Scene s = new Scene(SpellCatalog.IGNITE, 30)) {
            s.stat(0, -12); // Strength 6 can only roll 1–2 damage against the keg's 4 HP.
            var keg = item(s, 704);
            Equipment.load(GameDataLoader.STATIC_DIR, s.f.data.records);
            assertTrue(s.scripts.place(keg, 11, 9, 0));
            int[] blasts = {0};
            s.f.sim.combat.onSound(id -> { if (id == 9) blasts[0]++; });
            assertNull(s.magic.cast(SpellCatalog.IGNITE, keg));
            advance(s, 0);
            assertNotNull(keg.currentChunk);
            assertEquals(blasts[0], 0);
            for (int i = 0; i < 30; i++) s.f.sim.combat.animate(.1, s.f.sim, s.f.data.collision);
            advance(s, 40);
            assertNull(keg.currentChunk);
            assertEquals(blasts[0], 1);
        }
    }

    @Test public void utilityMissiles() throws Exception {
        for (int spell : new int[]{2, 6, 22, 65}) {
            try (Scene s = new Scene(spell, 30)) {
                var target = item(s, 481);
                assertTrue(s.scripts.place(target, 11, 9, 0));
                assertNull(s.magic.cast(spell, target));
                advance(s, 0);
                assertEquals(s.f.sim.combat.projectiles.size(), 1, "spell " + spell + s.messages);
            }
        }
    }
}
