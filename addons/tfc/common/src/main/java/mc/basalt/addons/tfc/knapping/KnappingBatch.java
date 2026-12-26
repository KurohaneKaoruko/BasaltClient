package mc.basalt.addons.tfc.knapping;

/** Finite, explicitly started batches. Only an observed inventory transfer advances the count. */
public final class KnappingBatch {
    public enum State { CRAFTING, COLLECTING, REOPENING, COMPLETE, STOPPED }
    private final int requested;
    private int completed;
    private State state = State.CRAFTING;
    private long since;

    public KnappingBatch(int requested, long tick) {
        if (requested < 2 || requested > 64) throw new IllegalArgumentException("Batch size must be 2–64 crafts");
        this.requested = requested;
        since = tick;
    }

    public void collecting(long tick) { transition(State.CRAFTING, State.COLLECTING, tick); }
    public void collected(long tick) {
        if (state != State.COLLECTING) return;
        completed++;
        state = completed == requested ? State.COMPLETE : State.REOPENING;
        since = tick;
    }
    public void reopened(long tick) { transition(State.REOPENING, State.CRAFTING, tick); }
    private void transition(State from, State to, long tick) { if (state == from) { state = to; since = tick; } }
    public boolean timedOut(long tick) { return running() && state != State.CRAFTING && tick - since >= 100; }
    public void stop() { if (running()) state = State.STOPPED; }
    public boolean running() { return state != State.COMPLETE && state != State.STOPPED; }
    public State state() { return state; }
    public int requested() { return requested; }
    public int completed() { return completed; }
}
