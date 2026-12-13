package ultima7;

import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import static org.testng.Assert.*;

public class PortcullisInteractionTest {
    private CollisionTestWorld world;
    private PortcullisInteraction controls;
    private ObjectEntry gate;
    private ObjectEntry winch;

    @BeforeMethod
    public void createWorld() {
        world = new CollisionTestWorld();
        world.shape(271, true, false, 1, 4, 5).frames = new Frame[1];
        world.shape(272, true, false, 4, 1, 5).frames = new Frame[1];
        world.shape(949, true, false, 3, 2, 2).frames = new Frame[3];
        world.shape(950, true, false, 2, 3, 2).frames = new Frame[3];
        gate = world.object(272, 20, 20, 0);
        gate.quality = 7;
        winch = world.object(949, 18, 18, 0);
        winch.quality = 7;
        controls = new PortcullisInteraction(world.collision);
    }

    @Test
    public void raisingAnimatesTheWinchAndOnlyClearsTheWayAtFullHeight() {
        assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), -1);
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.RAISING);
        assertTrue(controls.moving());
        for (int lift = 1; lift <= 4; lift++) {
            controls.update(0.1f, 19, 18, 0, 4);
            assertEquals(gate.tz, lift);
            assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), lift < 4 ? -1 : 0);
            if (lift == 1) {
                assertEquals(winch.frameIndex, 1);
            }
        }
        assertFalse(controls.moving());
        assertEquals(winch.frameIndex, 0);
    }

    @Test
    public void doubleActivationLowersAnOpenGateAndBlocksWalkingAgain() {
        raise();
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.LOWERING);
        advance(4, 19, 18);
        assertEquals(gate.tz, 0);
        assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), -1);
    }

    @Test
    public void linkQualityTakesPrecedenceOverACloserUnrelatedGate() {
        ObjectEntry unrelated = world.object(271, 19, 19, 0);
        unrelated.quality = 9;
        raise();
        assertEquals(gate.tz, 4);
        assertEquals(unrelated.tz, 0);
    }

    @Test
    public void unmatchedWinchDoesNotOperateTheNearestGate() {
        winch.quality = 9;
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.NO_GATE);
        assertEquals(gate.tz, 0);
    }

    @Test
    public void remoteMechanismsMustBeApproachedBeforeUse() {
        assertEquals(controls.activate(winch, 30, 30, 0, 4), PortcullisInteraction.Result.TOO_FAR);
        assertEquals(gate.tz, 0);
    }

    @Test
    public void gateCannotBeLoweredOntoTheWalker() {
        raise();
        assertEquals(controls.activate(winch, 18, 20, 0, 4), PortcullisInteraction.Result.BLOCKED);
        assertEquals(gate.tz, 4);
    }

    @Test
    public void gateCannotBeLoweredThroughASolidObject() {
        raise();
        world.shape(1, true, false, 1, 1, 2);
        world.object(1, 18, 20, 0);
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.BLOCKED);
        assertEquals(gate.tz, 4);
    }

    @Test
    public void descendingGateStopsIfTheWalkerEntersAfterActivation() {
        raise();
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.LOWERING);
        assertTrue(controls.update(0.1f, 18, 20, 0, 4));
        assertEquals(gate.tz, 4);
        assertFalse(controls.update(0.1f, 18, 20, 0, 4));
    }

    @Test
    public void reversingMidAnimationReturnsToTheClosedPosition() {
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.RAISING);
        advance(2, 19, 18);
        assertEquals(gate.tz, 2);
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.LOWERING);
        advance(2, 19, 18);
        assertEquals(gate.tz, 0);
    }

    @Test
    public void linksWorkAcrossRegionBoundaries() {
        CollisionTestWorld other = new CollisionTestWorld();
        other.shape(272, true, false, 4, 1, 5).frames = new Frame[1];
        other.shape(950, true, false, 2, 3, 2).frames = new Frame[3];
        ObjectEntry linked = other.object(272, 260, 20, 0);
        ObjectEntry control = other.object(950, 254, 18, 0);
        linked.quality = control.quality = 3;
        PortcullisInteraction interaction = new PortcullisInteraction(other.collision);
        assertEquals(interaction.activate(control, 255, 18, 0, 4), PortcullisInteraction.Result.RAISING);
        for (int i = 0; i < 4; i++) {
            interaction.update(0.1f, 255, 18, 0, 4);
        }
        assertEquals(linked.tz, 4);
    }

    @Test
    public void completedWinchDoesNotOverrideLaterScriptedLift() {
        raise();
        UsecodeWorld scripts = new UsecodeWorld(world.regions, world.records);
        scripts.intrinsic(0x43, new Object[]{gate, 0}, gate);
        advance(4, 19, 18);
        assertEquals(gate.tz, 0);
        assertFalse(controls.moving());
        assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), -1);
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.RAISING);
    }

    @Test
    public void scriptedLiftUsesExultBoundsAndPreservesTile() {
        UsecodeWorld scripts = new UsecodeWorld(world.regions, world.records);
        scripts.intrinsic(0x43, new Object[]{gate, 19}, gate);
        assertEquals(gate.tz, 19);
        for (int invalid : new int[]{-1, 20}) {
            scripts.intrinsic(0x43, new Object[]{gate, invalid}, gate);
            assertEquals(gate.tz, 19);
        }
        assertEquals(ActorMotion.x(gate), 20);
        assertEquals(ActorMotion.y(gate), 20);
    }

    @Test
    public void initiallyRaisedGatesCanBeClosed() {
        gate.tz = 4;
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.LOWERING);
        advance(4, 19, 18);
        assertEquals(gate.tz, 0);
    }

    private void raise() {
        assertEquals(controls.activate(winch, 19, 18, 0, 4), PortcullisInteraction.Result.RAISING);
        advance(4, 19, 18);
    }

    private void advance(int steps, int x, int y) {
        for (int i = 0; i < steps; i++) {
            controls.update(0.1f, x, y, 0, 4);
        }
    }
}
