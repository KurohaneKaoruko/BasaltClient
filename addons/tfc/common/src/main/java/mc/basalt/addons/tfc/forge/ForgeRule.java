package mc.basalt.addons.tfc.forge;

import java.util.Locale;

/** Recipe rules constrain the most recent three actions, not the entire forging history. */
public record ForgeRule(String action, Order order) {
    private static final ForgeAction[] ACTIONS = ForgeAction.values();
    public enum Order { ANY, NOT_LAST, LAST, SECOND_LAST, THIRD_LAST }

    public static ForgeRule parse(String name) {
        int split = name.indexOf('_');
        if (split < 0) throw new IllegalArgumentException("Invalid forging rule: " + name);
        String action = name.substring(0, split).toUpperCase(Locale.ROOT);
        if (!java.util.Set.of("HIT", "DRAW", "PUNCH", "BEND", "UPSET", "SHRINK").contains(action))
            throw new IllegalArgumentException("Unsupported forging action: " + action);
        return new ForgeRule(action, Order.valueOf(name.substring(split + 1).toUpperCase(Locale.ROOT)));
    }

    public boolean matches(int history) {
        return switch (order) {
            case LAST -> matchesAction(history % 9);
            case SECOND_LAST -> matchesAction(history / 9 % 9);
            case THIRD_LAST -> matchesAction(history / 81 % 9);
            case ANY -> matchesAction(history % 9) || matchesAction(history / 9 % 9) || matchesAction(history / 81 % 9);
            case NOT_LAST -> matchesAction(history / 9 % 9) || matchesAction(history / 81 % 9);
        };
    }

    private boolean matchesAction(int encoded) {
        if (encoded == 0) return false;
        ForgeAction step = ACTIONS[encoded - 1];
        return action.equals("HIT") ? step.ordinal() <= ForgeAction.HIT_HARD.ordinal() : action.equals(step.name());
    }
}
