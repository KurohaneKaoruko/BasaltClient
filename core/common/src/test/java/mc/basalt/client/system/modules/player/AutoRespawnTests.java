package mc.basalt.client.system.modules.player;

/** Standalone checks for AutoRespawn policy, invoked by the shared regression entrypoint. */
public final class AutoRespawnTests {
    private static int checks;

    private AutoRespawnTests() {
    }

    public static void main(String[] args) {
        defaultsRemainCompatible();
        eligibility();
        delayConversion();
        System.out.println("AutoRespawn checks passed: " + checks);
    }

    private static void defaultsRemainCompatible() {
        AutoRespawn module = new AutoRespawn();
        check(module.getSettings().size() == 2, "AutoRespawn exposes only the selected practical settings");
        check(module.getSettings().get(0).getName().equals("重生延迟（秒）")
                        && module.getSettings().get(0).getDefaultValue().equals(0.0),
                "Configurations without a delay setting keep immediate respawn behavior");
        check(module.getSettings().get(1).getName().equals("仅单人世界")
                        && module.getSettings().get(1).getDefaultValue().equals(false),
                "Configurations without a singleplayer restriction remain unrestricted");
    }

    private static void eligibility() {
        check(AutoRespawn.canRespawn(true, true, true, false, false, false),
                "Automatic respawn remains enabled outside singleplayer by default");
        check(!AutoRespawn.canRespawn(false, true, true, false, true, false),
                "Do not respawn before player, level, and game mode initialization");
        check(!AutoRespawn.canRespawn(true, false, true, false, true, false),
                "Do not respawn when the player is alive");
        check(!AutoRespawn.canRespawn(true, true, false, false, true, false),
                "Do not respawn behind an unrelated screen");
        check(!AutoRespawn.canRespawn(true, true, true, true, false, false),
                "Singleplayer-only mode rejects multiplayer worlds");
        check(AutoRespawn.canRespawn(true, true, true, true, true, false),
                "Singleplayer-only mode allows an integrated world");
        check(!AutoRespawn.canRespawn(true, true, true, false, false, true),
                "World transitions pause respawn until the death screen has closed");
    }

    private static void delayConversion() {
        check(AutoRespawn.delayTicks(0.0) == 0, "Zero delay preserves immediate respawn");
        check(AutoRespawn.delayTicks(0.01) == 1, "Positive sub-tick delays round up safely");
        check(AutoRespawn.delayTicks(0.5) == 10, "Half a second is twenty-tick based");
        check(AutoRespawn.delayTicks(1.25) == 25, "Fractional delays convert to whole ticks");
        check(AutoRespawn.delayTicks(-1.0) == 0, "Negative delays cannot create a wait");
        check(AutoRespawn.delayTicks(100.0) == 200, "Delay conversion stays within the configured maximum");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
