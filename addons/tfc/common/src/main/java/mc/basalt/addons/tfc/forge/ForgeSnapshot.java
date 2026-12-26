package mc.basalt.addons.tfc.forge;

import java.util.List;

/** An immutable view of authoritative client-synchronized menu data. No predicted item mutation. */
public record ForgeSnapshot(Object context, int work, int target, int history, int total,
                            int limit, int tolerance, List<ForgeRule> rules) {
    public ForgeSnapshot {
        rules = List.copyOf(rules);
        if (context == null || limit < 1 || limit > 150 || work < 0 || work > limit || target < 0 || target > limit
                || history < 0 || history >= 729 || total < 0 || tolerance < 0 || rules.isEmpty() || rules.size() > 3)
            throw new IllegalArgumentException("Invalid synchronized anvil state");
    }

    public boolean complete(int progress, int recent) {
        return Math.abs(progress - target) <= tolerance && rules.stream().allMatch(rule -> rule.matches(recent));
    }

    public static int append(int history, ForgeAction action) {
        return history % 81 * 9 + action.ordinal() + 1;
    }

    public boolean acknowledged(ForgeSnapshot before, ForgeAction action) {
        return context.equals(before.context) && total == before.total + 1 && work == before.work + action.movement()
                && history == append(before.history, action) && target == before.target && limit == before.limit
                && tolerance == before.tolerance && rules.equals(before.rules);
    }
}
