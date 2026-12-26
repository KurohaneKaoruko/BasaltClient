package mc.basalt.client.system.modules.combat;

import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.system.settings.BooleanSetting;
import java.util.UUID;

public final class KillauraTests {
    public static void main(String[] args) {
        Killaura aura = new Killaura();
        UUID account = UUID.randomUUID(), ordinary = UUID.randomUUID();
        BooleanSetting players = (BooleanSetting) aura.getSettings().stream()
                .filter(option -> option.getName().equals("攻击玩家")).findFirst().orElseThrow();
        if (players.get() || aura.canTargetPlayer(ordinary)) throw new AssertionError("Player attacks must be opt-in");
        players.set(true);
        AIAccounts.controlled(account, true);
        try {
            if (aura.canTargetPlayer(account)) throw new AssertionError("A saved player opt-in must never target an AI account");
            if (!aura.canTargetPlayer(ordinary)) throw new AssertionError("Ordinary players still use the configured preference");
        } finally { AIAccounts.controlled(account, false); }
        if (!aura.canTargetPlayer(account)) throw new AssertionError("A released account is no longer AI controlled");
        System.out.println("Killaura player checks passed: 4");
    }
}
