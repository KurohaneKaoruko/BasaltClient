package mc.basalt.client.system.modules.tweaks;

public final class TweakSign {
    private static String[] copied;
    private TweakSign() { }
    public static void remember(String[] lines) { copied = lines.clone(); }
    public static String[] copied() { return copied == null ? null : copied.clone(); }
}
