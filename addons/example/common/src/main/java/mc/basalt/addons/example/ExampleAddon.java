package mc.basalt.addons.example;

import mc.basalt.client.BasaltClient;

/** Minimal use of the core dependency without introducing a runtime plugin API. */
public final class ExampleAddon {
    private ExampleAddon() { }

    public static void init() {
        BasaltClient.LOG.info("Basalt Example addon loaded with Basalt {}", BasaltClient.version());
    }
}
