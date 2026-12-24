package ultima7;

import java.util.ArrayList;
import com.badlogic.gdx.Audio;
import com.badlogic.gdx.audio.Sound;
import static org.mockito.Mockito.*;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class CombatEncounterTest {
    @Test public void combatSoundsCacheEachIdAndReleaseBuffers() {
        GameData game = new GameData();
        for (int i = 0; i < 2; i++) {
            var shape = new GameData.ShapeRecord(i, 0, 0, new byte[0]);
            shape.attackSound = 8;
            game.records.add(shape);
        }
        Audio audio = mock(Audio.class);
        var buffers = new ArrayList<Sound>();
        when(audio.newSound(any(utils.PcmWave.class))).thenAnswer(call -> {
            Sound buffer = mock(Sound.class);
            buffers.add(buffer);
            return buffer;
        });
        try (var sounds = new CombatSounds(game, audio)) {
            sounds.play(8, 0);
            sounds.play(-1, 1);
            sounds.play(8, .3f);
            sounds.play(8, .3f);
        }
        assertEquals(buffers.size(), 5);
        for (Sound sound : buffers) verify(sound).dispose();
        assertEquals(buffers.stream().filter(s -> mockingDetails(s).getInvocations().size() == 3).count(), 1L);
        for (Sound sound : buffers) verify(sound, never()).play(0f);
    }

    @Test public void adlibCombatEffectsDecodeWithGameAudioBackend() throws Exception {
        var effects = CombatSounds.loadBank(GameDataLoader.STATIC_DIR);
        assertEquals(effects.size(), 116);
        for (int id : new int[]{0, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 37, 38, 54, 61, 64, 65, 66, 67, 68, 86, 107}) {
            byte[] samples = utils.AdlibEffect.render(effects.get(id));
            assertNotNull(samples, "Missing effect " + id);
            var wav = new utils.PcmWave(samples, utils.AdlibEffect.RATE);
            try (var pcm = new com.badlogic.gdx.backends.lwjgl.audio.Wav.WavInputStream(wav)) {
                assertEquals(pcm.sampleRate, 49716);
                assertEquals(pcm.channels, 1);
                assertEquals(pcm.bitDepth, 16);
                assertEquals(pcm.readAllBytes(), samples);
                int peak = 0;
                for (int i = 1; i < samples.length; i += 2) peak = Math.max(peak, Math.abs(samples[i]));
                assertTrue(peak > 0, "Silent effect " + id);
            }
        }
    }

    @Test public void invalidOrLoopingEffectsAreSkipped() {
        assertNull(utils.AdlibEffect.render(null));
        assertNull(utils.AdlibEffect.render(new byte[59]));
        byte[] loop = new byte[60];
        loop[0] = 60;
        loop[2] = loop[3] = -1;
        assertNull(utils.AdlibEffect.render(loop));
    }

    private Fixture encounter() {
        Fixture f = new Fixture(9, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]));
        for (GameData.Frame frame : f.allocated) frame.pixels.put(0, (byte) 1);
        f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
        return f;
    }

    private void prepare(Fixture f, ObjectEntry actor, int points) {
        f.world.intrinsic(0x21, new Object[]{actor, 1, 30}, actor);
        var info = f.data.shape(101, false, false, 1, 1, 1);
        info.damage = points;
        info.autoHit = true;
        ObjectEntry item = new ObjectEntry();
        item.owner = actor;
        item.shapeIndex = 101;
        item.inventorySlot = Equipment.Slot.HAND.id;
        actor.contents.add(item);
    }

    private CombatControls engage(Fixture f) {
        CombatControls c = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                f.data.collision, message -> fail(message));
        c.select(f.npc);
        return c;
    }

    @Test public void avatarCanCatchAndFinishFleeingMonsterWithSlowSwing() {
        try (Fixture f = encounter()) {
            f.npc.npc.spawnEgg = new ObjectEntry();
            prepare(f, f.avatar, 127);
            f.data.records.get(101).attackAnimation = 3;
            f.world.applyCombatDamage(f.npc, 16);
            var controls = engage(f);
            f.run(.9);
            assertTrue(f.sim.state(f.npc).fleeing);
            int distance = CombatAI.distance(f.avatar, f.npc);
            assertTrue(distance > 1 && distance <= 4);
            for (int i = 0; i < 50 && !f.world.isDead(f.npc); i++) {
                controls.stepAvatar();
                f.run(.1);
            }
            assertTrue(f.world.isDead(f.npc));
            assertEquals(f.world.actorProperties(f.avatar)[8], 9);
        }
    }

    @Test public void missingAttackSoundStillPlaysSwingAndHit() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 1);
            engage(f);
            var sounds = new ArrayList<Integer>();
            f.sim.combat.onSound(sounds::add);
            f.run(.8);
            assertEquals(sounds, java.util.List.of(CombatSounds.SWING, CombatSounds.HIT));
        }
    }

    @Test public void avatarAttackRunsAllPosesAndImpactsOnlyOnceAfterResume() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 1);
            var controls = engage(f);
            f.data.records.get(101).attackSound = 3;
            var sounds = new ArrayList<Integer>();
            f.sim.combat.onSound(sounds::add);
            var hits = new ArrayList<CombatSystem.Impact>();
            f.sim.combat.onImpact(hits::add);
            f.run(.2);
            assertEquals(f.avatar.frameIndex & 15, 3);
            assertEquals(f.world.persistentFrame(f.avatar) & 15, 0);
            f.run(.2);
            assertEquals(f.avatar.frameIndex & 15, 5);
            controls.togglePause();
            f.run(2);
            assertEquals(f.avatar.frameIndex & 15, 5);
            controls.togglePause();
            f.run(.2);
            assertEquals(f.avatar.frameIndex & 15, 6);
            assertEquals(f.world.health(f.npc), 18);
            f.run(.2);
            assertEquals(hits.size(), 1);
            assertEquals(sounds, java.util.List.of(3, 4));
            assertSame(hits.get(0).target, f.npc);
            assertTrue(hits.get(0).damage > 0);
            assertEquals(f.world.health(f.npc), 18 - hits.get(0).damage);
            assertEquals(f.avatar.frameIndex & 15, 0);
        }
    }

    @Test public void steppingAwayOrMovingPreventsImpactUntilAutoFightResumes() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 127);
            var controls = engage(f);
            f.run(.4);
            assertTrue(new ActorMotion(f.data.collision, f.npc).move(14, 8, 0));
            f.run(.5);
            assertEquals(f.world.health(f.npc), 18);
            assertTrue(new ActorMotion(f.data.collision, f.npc).move(9, 8, 0));
            f.run(.3);
            assertTrue(f.sim.combat.attacking(f.avatar));
            controls.move(8, 12);
            f.run(1);
            assertEquals(f.world.health(f.npc), 18);
            assertFalse(f.sim.combat.attacking(f.avatar));
            controls.clearSelection();
            f.run(2);
            assertTrue(f.world.isDead(f.npc));
            assertFalse(controls.active);
        }
    }

    @Test public void avatarSwitchesOpponentsAndLeavesSleepingMonsterForManualSelection() {
        try (Fixture f = encounter()) {
            ObjectEntry second = f.person(2, 8, 9, NpcSimulation.COMBAT);
            ObjectEntry down = f.person(3, 7, 8, NpcSimulation.COMBAT);
            down.npc.spawnEgg = new ObjectEntry();
            prepare(f, f.avatar, 127);
            f.avatar.npc.properties[1] = 30;
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            for (ObjectEntry foe : new ObjectEntry[]{f.npc, second, down}) {
                world.intrinsic(0x3d, new Object[]{foe, CombatAI.EVIL}, foe);
            }
            world.applyCombatDamage(down, world.health(down));
            var controls = new CombatControls(world, sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, message -> fail(message));
            var hits = new ArrayList<ObjectEntry>();
            sim.combat.onImpact(hit -> {
                if (hit.actor == f.avatar) hits.add(hit.target);
            });
            for (int i = 0; i < 140; i++) sim.act(.05f);
            assertEquals(hits.size(), 2);
            assertFalse(hits.contains(down));
            assertFalse(controls.active);
            assertNull(controls.engagedOpponent());
        }
    }

    @Test public void npcCanDefeatAvatarAndSimulationStops() {
        try (Fixture f = encounter()) {
            prepare(f, f.npc, 127);
            f.run(2);
            assertTrue(f.world.isDead(f.avatar));
            assertEquals(f.world.health(f.avatar), -50);
            assertEquals(f.avatar.frameIndex & 15, 13);
            assertNull(f.sim.state(f.npc).opponent);
            double at = f.sim.elapsedSeconds();
            f.run(1);
            assertEquals(f.sim.elapsedSeconds(), at);
        }
    }

    @Test public void companionEngagesWithoutManualOrders() {
        try (Fixture f = encounter()) {
            ObjectEntry enemy = f.person(2, 10, 8, NpcSimulation.COMBAT);
            prepare(f, f.npc, 127);
            f.npc.npc.properties[1] = 30;
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            world.setFlag(f.npc, 6, true);
            world.intrinsic(0x3d, new Object[]{enemy, CombatAI.EVIL}, enemy);
            for (int i = 0; i < 40; i++) sim.act(.05f);
            assertTrue(world.isDead(enemy));
            assertNull(sim.state(f.npc).opponent);
            assertEquals(sim.scheduleType(f.npc), NpcSimulation.FOLLOW);
        }
    }

    @Test public void companionFinishesDownedMonsterAfterStandingThreat() {
        try (Fixture f = encounter()) {
            ObjectEntry down = f.person(2, 10, 8, NpcSimulation.COMBAT);
            ObjectEntry standing = f.person(3, 9, 9, NpcSimulation.COMBAT);
            down.npc.spawnEgg = new ObjectEntry();
            prepare(f, f.npc, 127);
            f.npc.npc.properties[1] = 30;
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            world.setFlag(f.npc, 6, true);
            for (ObjectEntry foe : new ObjectEntry[]{down, standing}) {
                world.intrinsic(0x3d, new Object[]{foe, CombatAI.EVIL}, foe);
            }
            world.applyCombatDamage(down, world.health(down));
            var targets = new ArrayList<ObjectEntry>();
            sim.combat.onImpact(hit -> {
                if (hit.actor == f.npc) targets.add(hit.target);
            });
            for (int i = 0; i < 100; i++) sim.act(.05f);
            assertEquals(targets, java.util.List.of(standing, down));
            assertTrue(world.isDead(down));
        }
    }

    @Test public void knockoutClearsOrdersWithoutPausingAndCannotBeBypassedByAwaken() {
        try (Fixture f = encounter()) {
            prepare(f, f.npc, 1);
            f.world.intrinsic(0x21, new Object[]{f.npc, 0, -15}, f.npc);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 3, -16}, f.avatar);
            var warnings = new ArrayList<String>();
            var controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, warnings::add);
            controls.select(f.npc);
            f.run(2);
            assertFalse(controls.paused());
            assertTrue(warnings.contains("Avatar is down"));
            assertEquals(f.world.health(f.avatar), 0);
            assertFalse(f.world.isDead(f.avatar));
            assertNull(controls.order(f.avatar));
            f.world.setFlag(f.avatar, 1, false);
            assertTrue(f.world.cannotAct(f.avatar, false));
        }
    }

    @Test public void sleepingMonsterCanBeRetargetedAfterKnockout() {
        try (Fixture f = encounter()) {
            f.npc.npc.spawnEgg = new ObjectEntry();
            prepare(f, f.avatar, 127);
            var controls = engage(f);
            f.world.applyCombatDamage(f.npc, 18);
            double wake = f.sim.wakeAt(f.npc);
            assertTrue(wake > 0);
            assertEquals(f.world.applyCombatDamage(f.npc, 6), 6);
            assertEquals(f.sim.wakeAt(f.npc), wake);
            assertTrue(f.sim.validOpponent(f.avatar, f.npc));
            assertNull(controls.engagedOpponent());
            controls.select(f.npc);
            f.run(2);
            assertTrue(f.world.isDead(f.npc));
            assertEquals(f.sim.wakeAt(f.npc), 0.0);
            assertNull(controls.order(f.avatar));
            assertFalse(f.sim.validOpponent(f.avatar, f.npc));
        }
    }

    @Test public void avatarCanSelectUnconsciousFixedEnemyForFinishingBlow() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 127);
            var controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, message -> fail(message));
            f.world.applyCombatDamage(f.npc, 20);
            f.run(.3);
            assertTrue(f.world.asleep(f.npc));
            assertNull(controls.engagedOpponent());
            controls.select(f.npc);
            assertSame(controls.engagedOpponent(), f.npc);
            f.run(2);
            assertTrue(f.world.isDead(f.npc));
            assertNull(controls.order(f.avatar));
        }
    }

    @Test public void unconsciousAtBoundaryAndDeadBelowIt() {
        try (Fixture f = encounter()) {
            assertEquals(f.world.applyCombatDamage(f.npc, 24), 24);
            assertEquals(f.world.health(f.npc), -6);
            assertFalse(f.world.isDead(f.npc));
            assertTrue(f.world.asleep(f.npc));
            assertTrue(f.sim.validOpponent(f.avatar, f.npc));
            for (int i = 0; i < 7; i++) f.world.recoverConsciousness(f.npc);
            f.run(3);
            assertFalse(f.world.asleep(f.npc));
            assertEquals(f.world.health(f.npc), 1);
            f.world.applyCombatDamage(f.npc, 8);
            assertTrue(f.world.isDead(f.npc));
            assertEquals(f.world.intrinsic(0x37, new Object[]{f.npc}, f.avatar), 1);
            assertEquals(f.sim.wakeAt(f.npc), 0.0);
        }
    }

    @Test public void companionCanReachTrollLootOutsideAvatarRange() {
        try (Fixture f = new Fixture(15, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]))) {
            f.world.setFlag(f.npc, 6, true);
            f.data.shape(778, false, false, 1, 1, 1).frames = f.data.records.get(100).frames;
            ObjectEntry body = f.data.object(778, 17, 8, 0);
            body.frameIndex = 5;
            var map = f.data.collision;
            assertFalse(map.canReach(f.avatar, body));
            assertFalse(f.world.canAccessContainer(body, map));
            body.corpse = true;
            assertTrue(f.world.canAccessContainer(body, map));
            f.data.shape(101, true, false, 1, 1, 5);
            ObjectEntry wall = f.data.object(101, 16, 8, 0);
            wall.fixed = true;
            assertFalse(f.world.canAccessContainer(body, map));
            Inventory.detach(wall);
            f.world.applyCombatDamage(f.npc, f.world.health(f.npc));
            assertFalse(f.world.canAccessContainer(body, map));
        }
    }

    @Test public void companionDeathPreservesIdentityAndFreesTheTile() {
        try (Fixture f = encounter()) {
            f.data.shape(400, true, false, 1, 1, 3).frames = f.data.records.get(100).frames;
            f.world.setFlag(f.npc, 6, true);
            prepare(f, f.npc, 1);
            ObjectEntry item = f.npc.contents.get(0);
            f.world.applyCombatDamage(f.npc, 25);
            ObjectEntry body = f.npc.body;
            assertNotNull(body);
            assertSame(f.world.actor(-1), f.npc);
            assertTrue(f.world.isParty(f.npc));
            assertEquals(f.world.partyMembers(), java.util.List.of(f.avatar));
            assertSame(item.owner, body);
            assertEquals(item.inventorySlot, -1);
            assertEquals(f.data.collision.findWalkingLift(9, 8, 0, 3), 0);
            f.run(10);
            assertTrue(f.world.isDead(f.npc));
            assertSame(f.npc.body, body);
            assertEquals(f.sim.wakeAt(f.npc), 0.0);
        }
    }

    @Test public void noBodyDropsPossessionsOnce() {
        try (Fixture f = encounter()) {
            prepare(f, f.npc, 1);
            ObjectEntry gear = f.npc.contents.get(0);
            f.world.applyCombatDamage(f.npc, 30);
            assertNull(f.npc.body);
            assertNull(gear.owner);
            assertSame(gear.currentChunk, f.npc.currentChunk);
            assertEquals(ActorMotion.x(gear), 9);
            assertEquals(ActorMotion.y(gear), 8);
            assertEquals(f.world.applyCombatDamage(f.npc, 30), 0);
            assertEquals(gear.currentChunk.objects.stream().filter(o -> o == gear).count(), 1L);
        }
    }

    @Test public void defeatClearsOrdersAndPreventsSimultaneousRetaliation() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 127);
            prepare(f, f.npc, 127);
            CombatControls controls = engage(f);
            f.run(2);
            assertTrue(f.world.isDead(f.npc));
            assertNull(controls.order(f.avatar));
            assertNull(controls.target);
            assertEquals(f.world.health(f.avatar), 18);
            assertEquals(f.npc.frameIndex & 15, 13);
        }
    }

    @Test public void originalPoseFallbackAndBlockedFeedback() {
        try (Fixture f = encounter()) {
            prepare(f, f.avatar, 0);
            f.data.records.get(100).frames[53].pixels.put(0, (byte) GameData.Palette.TRANSPARENT_INDEX);
            f.data.records.get(101).attackSound = 2;
            var sounds = new ArrayList<Integer>();
            f.sim.combat.onSound(sounds::add);
            var hits = new ArrayList<CombatSystem.Impact>();
            f.sim.combat.onImpact(hits::add);
            engage(f);
            f.run(.4);
            assertEquals(f.avatar.frameIndex, 56);
            f.run(.4);
            assertEquals(hits.get(0).text, "Blocked");
            assertEquals(f.world.health(f.npc), 18);
        }
    }
}
