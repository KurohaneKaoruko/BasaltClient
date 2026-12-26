package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;

import java.util.UUID;

/** Session metadata, target routing and persistent preferences remain independent of account credentials. */
public final class AIPlayerSessionTests {
    private static int checks;
    public static void main(String[] args) throws Exception {
        sharedMemoryOwner();
        AIPlayer players = new AIPlayer();
        String first = players.addSession("FirstAI", null, 16);
        players.chatEnabled.set(true); players.progressReports.set(false);
        String second = players.addSession("SecondAI", null, 32);
        check(!players.chatEnabled.get() && players.progressReports.get(), "New sessions have separate communication defaults");
        players.selectSession(first);
        check(players.chatEnabled.get() && !players.progressReports.get(), "Selecting an earlier session restores its own switches");
        check(players.selectedSessionId().equals(first), "Native session selection selects a stable identity");
        players.selectSession(second);
        reject(() -> players.addSession("firstai", null, 32), "Duplicate singleplayer identities are rejected ignoring case");
        UUID account = UUID.randomUUID(); String bound = players.addSession("AccountAI", account, 24);
        reject(() -> players.addSession("OtherName", account, 24), "One connected account cannot be bound to multiple AI sessions");
        players.selectSession(first);
        check(players.selectOrCreateAccountSession("AccountAI", account, 32).equals(bound)
                        && players.selectedSessionId().equals(bound) && players.sessionViews().size() == 3,
                "Handing off a known account selects the original session without duplicating it");
        JsonObject saved = players.captureSessions();
        check(saved.getAsJsonArray("sessions").size() == 3 && !saved.toString().contains("accessToken") && !saved.toString().contains("apiKey"), "Session metadata includes identities and preferences without account credentials");
        AIPlayer restored = new AIPlayer(); restored.restoreSessions(saved);
        restored.selectSession(first);
        check(restored.chatEnabled.get() && !restored.progressReports.get(), "Session preferences restore from saved metadata");
        check(!restored.selectedEnabled(), "Restoring metadata never starts or resumes a task");
        restored.selectSession(bound);
        restored.removeSession(second);
        check(restored.sessionViews().size() == 2 && restored.selectedSessionId().equals(bound), "Removing a different session preserves the current selection");
        check(!restored.selectedEnabled(), "Selecting or removing metadata cannot acquire input or start a controller");
        AIPlayer retry = new AIPlayer();
        String pending = retry.addSession("RetryAI", null, 19);
        JsonObject interrupted = retry.captureSessions();
        interrupted.getAsJsonArray("sessions").get(0).getAsJsonObject().addProperty("kind", "offline");
        AIPlayer resumed = new AIPlayer();
        resumed.restoreSessions(interrupted);
        UUID offline = net.minecraft.core.UUIDUtil.createOfflinePlayerUUID("RetryAI");
        check(resumed.selectOrCreateAccountSession("RetryAI", offline, 32).equals(pending)
                        && resumed.sessionViews().size() == 1 && resumed.sessionViews().get(0).getAsJsonObject().get("radius").getAsInt() == 19,
                "Selecting a saved account after a failed offline join preserves the session and radius");
        UUID other = UUID.randomUUID();
        check(!resumed.selectOrCreateAccountSession("RetryAI", other, 32).equals(pending),
                "A different profile with the same name cannot take over the offline conversation");
        reject(() -> players.addSession("Bad Name", null, 32), "Invalid player names cannot enter the session catalogue");
        reject(() -> players.addSession("BadRange", null, Double.NaN), "Invalid radii cannot enter persistent metadata");
        System.out.println("AI player session checks passed: " + checks);
    }
    private static void sharedMemoryOwner() throws Exception {
        var registry = mc.basalt.client.system.modules.Modules.get().getAll();
        var previous = new java.util.ArrayList<>(registry);
        var platform = mc.basalt.client.BasaltClient.PLATFORM;
        var directory = java.nio.file.Files.createTempDirectory("basalt-session-owner-");
        UUID id = UUID.randomUUID();
        AIControl control = new AIControl();
        try {
            registry.clear(); registry.add(control);
            mc.basalt.client.BasaltClient.PLATFORM = new mc.basalt.client.platform.Platform() {
                @Override public String getLoaderName() { return "test"; }
                @Override public String getModVersion() { return "test"; }
                @Override public java.nio.file.Path getGameDir() { return directory; }
                @Override public void registerKeyMapping(net.minecraft.client.KeyMapping mapping) { }
            };
            AISessionMemory legacy = control.sessionMemory(id);
            AIPlayerSession restored = new AIPlayerSession(id.toString(), "RestoredAI", UUID.randomUUID(), 32);
            check(restored.memory() == legacy, "Legacy control and restored account metadata share one live memory writer");
            legacy.putNote("retained", "Original account memory");
            check(restored.memory().state().getAsJsonArray("notes").size() == 1,
                    "Account migration retains existing memory instead of overwriting a second stale copy");
            AIPlayerSession other = new AIPlayerSession(UUID.randomUUID().toString(), "OtherAI", UUID.randomUUID(), 32);
            check(other.memory() != legacy && other.memory().state().getAsJsonArray("notes").isEmpty(),
                    "Different account sessions never borrow the migrated account memory");
            legacy.flushAsync().get(3, java.util.concurrent.TimeUnit.SECONDS);
        } finally { registry.clear(); registry.addAll(previous); mc.basalt.client.BasaltClient.PLATFORM = platform; }
    }
    private static void reject(Runnable action, String text) { try { action.run(); throw new AssertionError(text); } catch (IllegalArgumentException expected) { checks++; } }
    private static void check(boolean value, String text) { checks++; if (!value) throw new AssertionError(text); }
}
