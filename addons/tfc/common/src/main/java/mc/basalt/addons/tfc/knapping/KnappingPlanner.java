package mc.basalt.addons.tfc.knapping;

/** Mirrors and offsets follow TFC's matcher; rotations are deliberately not invented. */
public final class KnappingPlanner {
    private KnappingPlanner() { }

    public record Preview(int target, int missing, int remaining, int left, int top, boolean mirrored) {
        public boolean reachable() { return missing == 0; }
    }

    public static Preview preview(int current, KnappingPattern pattern) {
        if ((current & ~KnappingPattern.FULL) != 0) throw new IllegalArgumentException("Invalid grid");
        Preview best = null;
        for (int x = 0; x <= 5 - pattern.width(); x++) {
            for (int y = 0; y <= 5 - pattern.height(); y++) {
                for (boolean mirrored : new boolean[]{false, true}) {
                    int target = pattern.placed(x, y, mirrored);
                    Preview option = new Preview(target, target & ~current,
                            Integer.bitCount(current & ~target), x, y, mirrored);
                    if (better(option, best)) best = option;
                }
            }
        }
        return best;
    }

    private static boolean better(Preview option, Preview best) {
        if (best == null) return true;
        int missing = Integer.bitCount(option.missing()), previous = Integer.bitCount(best.missing());
        return missing < previous || missing == previous && option.remaining() < best.remaining();
    }
}
