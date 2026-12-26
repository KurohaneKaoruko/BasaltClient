package mc.basalt.addons.tfc.knapping;

/** The only permitted count change during a run is TFC's first-chip consumption. */
public final class KnappingMaterial {
    private KnappingMaterial() { }

    public static boolean valid(int original, int live, int amount, boolean onComplete, boolean modified, boolean sameData) {
        if (amount < 0 || original < 1 || live < 0 || original < amount) return false;
        boolean mayHaveConsumed = !onComplete && modified;
        if (live == 0) return mayHaveConsumed && original == amount;
        return sameData && (live == original || mayHaveConsumed && live == original - amount);
    }
}
