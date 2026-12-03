package mc.basalt.client.system.modules.movement;

/** Pure movement guards used by AutoWalk and regression checks. */
public final class AutoWalkPolicy {
    private AutoWalkPolicy() {
    }

    public record Movement(int forward, int strafe) {
    }

    public static Movement movement(String direction) {
        return switch (direction) {
            case "后退" -> new Movement(-1, 0);
            case "左移" -> new Movement(0, -1);
            case "右移" -> new Movement(0, 1);
            default -> new Movement(1, 0);
        };
    }

    public static boolean mayControl(boolean hasPlayer, boolean hasLevel, boolean screenOpen,
                                     boolean alive, boolean spectator, boolean aiOwnsInput) {
        return hasPlayer && hasLevel && !screenOpen && alive && !spectator && !aiOwnsInput;
    }
}
