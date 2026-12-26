package mc.basalt.client.session.account;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;

/** Credential-free validation for account input and untrusted service responses. */
final class SessionAccountPolicy {
    static final int MAX_PROFILE_BYTES = 16 * 1024;
    static final int MAX_TOKEN_CHARS = 16 * 1024;
    static final String INVALID_NAME = "用户名必须为 3～16 位 ASCII 字母、数字或下划线。";
    static final String INVALID_TOKEN = "请输入 Minecraft 服务会话令牌（不含 Bearer 前缀），不支持微软原始令牌或密码。";
    static final String INVALID_PROFILE = "Minecraft 服务返回的角色资料无效，请重新获取会话令牌后重试。";
    static final String NETWORK_ERROR = "无法验证 Minecraft 会话，请检查网络后重试。";
    static final String UNAVAILABLE = "该账户已不可用，请刷新账户列表后重试。";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~+/-]+=*");
    private static final Pattern COMPACT_UUID = Pattern.compile("[A-Fa-f0-9]{32}");
    private static final Pattern UUID_TEXT = Pattern.compile("[A-Fa-f0-9]{8}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}-[A-Fa-f0-9]{12}");

    private SessionAccountPolicy() {
    }

    static String username(String name) {
        if (name == null || !NAME.matcher(name).matches()) throw failure(INVALID_NAME);
        return name;
    }

    static UUID offlineId(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username(name)).getBytes(StandardCharsets.UTF_8));
    }

    static UUID profileId(String text) {
        if (text == null) throw failure(INVALID_PROFILE);
        if (COMPACT_UUID.matcher(text).matches()) {
            text = text.substring(0, 8) + '-' + text.substring(8, 12) + '-' + text.substring(12, 16)
                    + '-' + text.substring(16, 20) + '-' + text.substring(20);
        } else if (!UUID_TEXT.matcher(text).matches()) {
            throw failure(INVALID_PROFILE);
        }
        UUID id = UUID.fromString(text);
        if (id.getMostSignificantBits() == 0 && id.getLeastSignificantBits() == 0) throw failure(INVALID_PROFILE);
        return id;
    }

    static String sessionToken(String token) {
        if (token == null) throw failure(INVALID_TOKEN);
        int start = 0;
        int end = token.length();
        while (start < end && token.charAt(start) == ' ') start++;
        while (end > start && token.charAt(end - 1) == ' ') end--;
        token = token.substring(start, end);
        if (token.isEmpty() || token.length() > MAX_TOKEN_CHARS || !TOKEN.matcher(token).matches()) {
            throw failure(INVALID_TOKEN);
        }
        return token;
    }

    static Profile profile(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_PROFILE_BYTES) throw failure(INVALID_PROFILE);
        try (JsonReader reader = new JsonReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)))) {
            reader.setLenient(false);
            String name = null;
            String id = null;
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "name" -> {
                        if (name != null || reader.peek() != JsonToken.STRING) throw failure(INVALID_PROFILE);
                        name = reader.nextString();
                    }
                    case "id" -> {
                        if (id != null || reader.peek() != JsonToken.STRING) throw failure(INVALID_PROFILE);
                        id = reader.nextString();
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw failure(INVALID_PROFILE);
            return new Profile(profileId(id), username(name));
        } catch (IOException | RuntimeException ignored) {
            // Do not expose response text, parser diagnostics, or nested exceptions to the UI.
            throw failure(INVALID_PROFILE);
        }
    }

    static void requireSuccess(int status) {
        switch (status) {
            case 200 -> { }
            case 401, 403 -> throw failure("会话令牌无效或已过期，请重新获取 Minecraft 服务会话令牌。");
            case 404 -> throw failure("该会话没有可用的 Minecraft Java 版角色，请确认账户已购买游戏并创建角色。");
            case 429 -> throw failure("Minecraft 服务请求过于频繁，请稍后重试。");
            default -> throw failure("Minecraft 会话验证失败，请检查服务状态并稍后重试。");
        }
    }

    static HttpResponse.BodySubscriber<byte[]> limitedBody() {
        return new LimitedBody();
    }

    static AccountException failure(String message) {
        return new AccountException(message);
    }

    record Profile(UUID id, String name) {
    }

    /** Only these locally generated messages are safe to display; remote causes are never retained. */
    static final class AccountException extends IllegalArgumentException {
        private AccountException(String message) {
            super(message);
        }
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            if (this.subscription != null || body.isDone()) {
                subscription.cancel();
                return;
            }
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (body.isDone()) return;
            long size = bytes.size();
            for (ByteBuffer buffer : buffers) size += buffer.remaining();
            if (size > MAX_PROFILE_BYTES) {
                subscription.cancel();
                body.completeExceptionally(failure(INVALID_PROFILE));
                return;
            }
            for (ByteBuffer buffer : buffers) {
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable ignored) {
            body.completeExceptionally(failure(NETWORK_ERROR));
        }

        @Override
        public void onComplete() {
            body.complete(bytes.toByteArray());
        }
    }
}
