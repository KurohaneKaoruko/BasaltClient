package mc.basalt.client.system.modules.tweaks;

import java.util.Arrays;
import java.util.Locale;

/** Registry-ID allow/deny lists, with namespace wildcards and whitespace tolerance. */
public final class TweakFilters {
    private TweakFilters() { }

    public static boolean matches(String list, String id) {
        return Arrays.stream(list.toLowerCase(Locale.ROOT).split("[,;\\s]+"))
                .filter(token -> !token.isBlank())
                .anyMatch(token -> token.equals(id) || token.equals("*")
                        || token.endsWith(":*") && id.startsWith(token.substring(0, token.length() - 1))
                        || !token.contains(":") && ("minecraft:" + token).equals(id));
    }

    public static boolean allows(String mode, String list, String id) {
        if (mode.equals("None")) return true;
        boolean match = matches(list, id);
        return mode.equals("Whitelist") ? match : !match;
    }
}
