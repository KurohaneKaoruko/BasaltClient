package mc.basalt.addons.tfc.forge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Breadth-first search of the finite (progress, last-three-actions) graph: exact minimum clicks. */
public final class ForgePlanner {
    private static final int HISTORIES = 729;
    private static final ForgeAction[] ACTIONS = ForgeAction.values();
    private ForgePlanner() { }

    public static Optional<List<ForgeAction>> solve(ForgeSnapshot input) {
        int count = (input.limit() + 1) * HISTORIES;
        int[] previous = new int[count], queue = new int[count];
        byte[] actionUsed = new byte[count];
        Arrays.fill(previous, -1);
        int start = input.work() * HISTORIES + input.history();
        boolean[] validHistory = new boolean[HISTORIES];
        for (int history = 0; history < HISTORIES; history++) {
            boolean matches = true;
            for (ForgeRule rule : input.rules()) if (!rule.matches(history)) { matches = false; break; }
            validHistory[history] = matches;
        }
        previous[start] = start;
        queue[0] = start;
        int read = 0, written = 1;
        while (read < written) {
            int state = queue[read++], work = state / HISTORIES, history = state % HISTORIES;
            if (Math.abs(work - input.target()) <= input.tolerance() && validHistory[history])
                return Optional.of(path(state, start, previous, actionUsed));
            for (ForgeAction action : ACTIONS) {
                int nextWork = work + action.movement();
                if (nextWork < 0 || nextWork > input.limit()) continue;
                int next = nextWork * HISTORIES + ForgeSnapshot.append(history, action);
                if (previous[next] != -1) continue;
                previous[next] = state; actionUsed[next] = (byte) action.ordinal(); queue[written++] = next;
            }
        }
        return Optional.empty();
    }

    private static List<ForgeAction> path(int state, int start, int[] previous, byte[] actionUsed) {
        List<ForgeAction> result = new ArrayList<>();
        for (int cursor = state; cursor != start; cursor = previous[cursor]) result.add(ACTIONS[actionUsed[cursor]]);
        Collections.reverse(result);
        return List.copyOf(result);
    }
}
