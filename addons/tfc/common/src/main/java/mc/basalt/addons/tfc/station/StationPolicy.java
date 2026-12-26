package mc.basalt.addons.tfc.station;

/** Pure decisions used on both TFC versions. Never assume a vanilla ingot size or a fixed yield. */
final class StationPolicy {
    enum Result { WAIT, CONFIRMED, CHANGED }
    private StationPolicy() { }
    static boolean fits(int amount, int capacity, int yield) {
        return amount >= 0 && yield > 0 && capacity > 0 && yield <= capacity - amount;
    }
    static Result melted(int before, int current, int yield, boolean sameMetal, boolean stillLoaded) {
        if (yield <= 0 || current < before || current > 0 && !sameMetal || current - before > yield) return Result.CHANGED;
        if (!stillLoaded && current - before == yield) return Result.CONFIRMED;
        return Result.WAIT;
    }
    static Result ground(int before, int current, int expected, int output, boolean spinning) {
        if (before < 1 || current < before - 1 || current > before || output < 0 || output > expected || expected <= 0)
            return Result.CHANGED;
        if (!spinning && current == before - 1 && output == expected) return Result.CONFIRMED;
        return Result.WAIT;
    }
    static Result poured(int before, int current, int capacity, int filled) {
        if (capacity <= 0 || before < capacity || current < before - capacity || current > before || filled < 0 || filled > capacity)
            return Result.CHANGED;
        return filled == capacity && current == before - capacity ? Result.CONFIRMED : Result.WAIT;
    }
    static boolean stone(double x, double y, double z) {
        return y >= 0.64 && y <= 0.87 && x > 0.20 && x < 0.80 && z > 0.20 && z < 0.80
                && !(x > 0.35 && x < 0.65 && z > 0.35 && z < 0.65);
    }
}
