package mc.basalt.client.session.account;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Loader bridge between the shared login screen and Minecraft-version-specific User factories. */
public final class MicrosoftAccountLogin {
    public record Account(UUID id, String name) { }

    public interface Provider {
        boolean vaultExists();
        boolean vaultUnlocked();
        String clientId();
        CompletableFuture<Account> add(String clientId, char[] vaultPassword);
        CompletableFuture<Void> unlock(char[] vaultPassword);
    }

    private static volatile Provider provider;

    private MicrosoftAccountLogin() { }

    public static void install(Provider value) { provider = value; }
    public static Provider provider() { return provider; }

    public static String errorMessage(Throwable failure) {
        for (int depth = 0; depth < 8 && failure != null; depth++) {
            if (failure instanceof java.util.concurrent.CompletionException
                    || failure instanceof java.util.concurrent.ExecutionException) {
                failure = failure.getCause();
            } else {
                break;
            }
        }
        if (failure instanceof java.util.concurrent.CancellationException) return "Microsoft 登录已取消。";
        if (failure instanceof IllegalArgumentException || failure instanceof IllegalStateException) {
            String message = failure.getMessage();
            if (message != null && message.length() <= 240) {
                String normalized = message.toLowerCase(java.util.Locale.ROOT);
                boolean looksLikeSecret = normalized.contains("token") || normalized.contains("credential")
                        || normalized.contains("refresh") || normalized.contains("bearer")
                        || java.util.regex.Pattern.compile("[A-Za-z0-9_./+=-]{24,}").matcher(message).find();
                if (!looksLikeSecret) return message;
            }
        }
        return "Microsoft 登录或账号库操作失败；请检查 Client ID、网络和账号库密码后重试。";
    }
}
