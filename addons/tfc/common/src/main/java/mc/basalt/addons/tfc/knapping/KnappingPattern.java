package mc.basalt.addons.tfc.knapping;

/** Loader-independent recipe pattern. On bits are material that must remain. */
public record KnappingPattern(int width, int height, int bits, boolean outsideOn) {
    public static final int FULL = (1 << 25) - 1;

    public KnappingPattern {
        if (width < 1 || width > 5 || height < 1 || height > 5
                || (bits & ~((1 << (width * height)) - 1)) != 0) {
            throw new IllegalArgumentException("Invalid knapping pattern");
        }
    }

    public int placed(int left, int top, boolean mirrored) {
        if (left < 0 || top < 0 || left + width > 5 || top + height > 5) {
            throw new IllegalArgumentException("Pattern does not fit the grid");
        }
        int mask = outsideOn ? FULL : 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int sourceX = mirrored ? width - 1 - x : x;
                int bit = 1 << (left + x + 5 * (top + y));
                mask = (bits & (1 << (sourceX + width * y))) != 0 ? mask | bit : mask & ~bit;
            }
        }
        return mask;
    }
}
