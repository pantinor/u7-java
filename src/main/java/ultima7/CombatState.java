package ultima7;

final class CombatState {

    private static final int COST = 30;
    private int points;
    private double elapsed;
    CombatSystem.Strike strike;
    boolean consideredAbility;

    void advance(double delta, int dexterity) {
        if (strike != null || ready()) {
            return;
        }
        elapsed += delta;
        while (elapsed >= NpcSimulation.STEP_SECONDS) {
            elapsed -= NpcSimulation.STEP_SECONDS;
            points += Math.max(0, dexterity);
            if (ready()) {
                elapsed = 0;
                break;
            }
        }
    }

    boolean ready() {
        return points >= COST;
    }

    void spend() {
        if (!ready()) {
            throw new IllegalStateException("Action not ready");
        }
        consideredAbility = false;
        points -= COST;
    }
}
