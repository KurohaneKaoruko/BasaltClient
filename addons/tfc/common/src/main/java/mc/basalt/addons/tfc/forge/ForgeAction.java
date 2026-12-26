package mc.basalt.addons.tfc.forge;

/** Public TFC button order and work deltas, identical in the supported 3.x and 4.x releases. */
public enum ForgeAction {
    HIT_LIGHT(-3), HIT_MEDIUM(-6), HIT_HARD(-9), DRAW(-15), PUNCH(2), BEND(7), UPSET(13), SHRINK(16);

    private final int movement;
    ForgeAction(int movement) { this.movement = movement; }
    public int movement() { return movement; }
}
