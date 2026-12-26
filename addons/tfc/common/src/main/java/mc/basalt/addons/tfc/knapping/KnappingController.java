package mc.basalt.addons.tfc.knapping;

import java.util.Objects;

/** A user-started, single-craft run. Predicted cells are not server acknowledgements. */
public final class KnappingController {
    public enum State { IDLE, REMOVING, WAITING, COMPLETE, STOPPED }
    public enum Stop { NONE, MANUAL, CONTEXT, MATERIAL, RECIPE, PATTERN, BUTTON, TIMEOUT, DISABLED }

    private Object context, recipe;
    private int expected, target, sent;
    private long nextAt, waitingSince;
    private State state = State.IDLE;
    private Stop reason = Stop.NONE;

    public boolean start(Object context, Object recipe, int current, int target, long tick) {
        reset();
        if (context == null || recipe == null || (current & ~KnappingPattern.FULL) != 0
                || (target & ~current) != 0) {
            stop(Stop.PATTERN);
            return false;
        }
        this.context = context;
        this.recipe = recipe;
        this.expected = current;
        this.target = target;
        nextAt = tick;
        waitingSince = tick;
        state = current == target ? State.WAITING : State.REMOVING;
        return true;
    }

    public int next(Object context, Object recipe, int current, boolean materialValid,
            boolean recipeValid, boolean resultMatches, long tick, int delay) {
        if (!running()) return -1;
        if (!Objects.equals(this.context, context)) return halt(Stop.CONTEXT);
        if (this.recipe != recipe || !recipeValid) return halt(Stop.RECIPE);
        if (!materialValid) return halt(Stop.MATERIAL);
        if (current != expected) return halt(Stop.PATTERN);
        if (state == State.WAITING) {
            if (resultMatches) state = State.COMPLETE;
            else if (tick - waitingSince >= 100) stop(Stop.TIMEOUT);
            return -1;
        }
        if (tick < nextAt) return -1;
        int remove = expected & ~target;
        int cell = Integer.numberOfTrailingZeros(remove);
        expected &= ~(1 << cell);
        sent++;
        nextAt = tick + Math.max(1, delay);
        if (expected == target) {
            state = State.WAITING;
            waitingSince = tick;
        }
        return cell;
    }

    private int halt(Stop stop) { stop(stop); return -1; }
    public void stop(Stop reason) { this.reason = reason; state = State.STOPPED; }
    public boolean running() { return state == State.REMOVING || state == State.WAITING; }
    public State state() { return state; }
    public Stop reason() { return reason; }
    public int sent() { return sent; }

    public void reset() {
        context = recipe = null;
        expected = target = sent = 0;
        nextAt = waitingSince = 0;
        state = State.IDLE;
        reason = Stop.NONE;
    }
}
