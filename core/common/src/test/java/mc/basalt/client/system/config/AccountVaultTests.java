package mc.basalt.client.system.config;

import mc.basalt.client.session.account.MicrosoftAccountLogin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

/** Standalone encrypted-vault checks; no Minecraft window, network, or external credentials. */
public final class AccountVaultTests {
    private static final UUID ID = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
    private static final String CLIENT_ID = "12345678-1234-4234-8234-123456789abc";
    private static final String REFRESH = "opaque-refresh-secret-for-account-vault-tests";
    private static int checks;

    private AccountVaultTests() { }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("basalt-account-vault-");
        try {
            AccountVault vault = new AccountVault(directory);
            char[] password = "correct horse battery staple".toCharArray();
            vault.create(CLIENT_ID, password);
            check(allZero(password), "Vault creation clears the caller's password buffer");
            check(vault.isUnlocked() && vault.exists(), "Creating a vault leaves it unlocked for the current session");
            check(vault.metadata().isEmpty(), "A new encrypted vault starts with no accounts");

            vault.add(ID, "Test_User", CLIENT_ID, REFRESH);
            Path vaultFile = directory.resolve("basalt/accounts.vault");
            String stored = Files.readString(vaultFile, StandardCharsets.UTF_8);
            check(!stored.contains(REFRESH), "Refresh credentials are not present in the vault file as plaintext");
            check(!stored.contains("correct horse battery staple"), "The vault password is not stored in the vault file");
            check(vault.metadata().size() == 1 && vault.metadata().getFirst().name().equals("Test_User"),
                    "Credential-free account metadata is readable before unlocking");
            check(vault.credential(ID).refreshToken().equals(REFRESH), "Unlocked credentials are available to the authenticator");
            check(!vault.credential(ID).toString().contains(REFRESH), "Credential diagnostics redact the refresh token");

            vault.lock();
            check(!vault.isUnlocked() && vault.credential(ID) == null, "Locking clears in-memory credentials and key state");
            char[] wrongPassword = "incorrect horse battery".toCharArray();
            rejects(() -> vault.unlock(wrongPassword), "A wrong vault password is rejected");
            check(allZero(wrongPassword), "A rejected unlock clears the caller's password buffer");
            check(!vault.isUnlocked(), "A rejected unlock does not leave a key installed");

            char[] correctPassword = "correct horse battery staple".toCharArray();
            vault.unlock(correctPassword);
            check(allZero(correctPassword), "A successful unlock clears the caller's password buffer");
            check(vault.credential(ID).refreshToken().equals(REFRESH), "The correct password decrypts the saved refresh credential");
            vault.update(ID, "Test_User2", CLIENT_ID, REFRESH + "-rotated");
            check(vault.metadata().getFirst().name().equals("Test_User2"), "Profile refresh updates visible metadata");

            AccountVault reopened = new AccountVault(directory);
            check(reopened.clientId().equals(CLIENT_ID), "The public Client ID setting survives reopening");
            check(reopened.metadata().getFirst().id().equals(ID), "Encrypted account metadata survives reopening");
            char[] reopenPassword = "correct horse battery staple".toCharArray();
            reopened.unlock(reopenPassword);
            check(reopened.credential(ID).refreshToken().equals(REFRESH + "-rotated"), "A reopened vault decrypts rotated credentials");
            reopened.remove(ID);
            check(reopened.metadata().isEmpty(), "Removing an account persists the updated encrypted catalog");

            rejects(() -> AccountVault.validateClientId("not-an-application-id"), "Malformed application IDs are rejected");
            check(!MicrosoftAccountLogin.errorMessage(new IllegalStateException(REFRESH)).contains(REFRESH),
                    "Unexpected authentication errors never expose credential text");
            System.out.println("Account vault checks passed: " + checks);
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static boolean allZero(char[] values) {
        for (char value : values) if (value != '\0') return false;
        return true;
    }

    private static void rejects(Runnable action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            check(!expected.toString().contains(REFRESH), message);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
