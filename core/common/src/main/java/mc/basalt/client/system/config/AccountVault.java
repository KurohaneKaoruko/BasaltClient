package mc.basalt.client.system.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Password-encrypted refresh-token vault for Microsoft-authenticated Minecraft accounts. */
public final class AccountVault {
    private static final int FORMAT = 1;
    private static final int KDF_ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 12;
    private static final int MAX_ACCOUNTS = 32;
    private static final int MAX_VAULT_BYTES = 768 * 1024;
    private static volatile AccountVault instance;

    public record AccountMetadata(UUID id, String name) { }

    /** Credential-bearing value with no generated accessors for diagnostics or serialization. */
    public static final class Credential {
        private final UUID id;
        private final String name;
        private final String clientId;
        private final String refreshToken;

        private Credential(UUID id, String name, String clientId, String refreshToken) {
            this.id = id;
            this.name = name;
            this.clientId = clientId;
            this.refreshToken = refreshToken;
        }

        public UUID id() { return id; }
        public String name() { return name; }
        public String clientId() { return clientId; }
        public String refreshToken() { return refreshToken; }

        @Override public String toString() { return "Credential[id=" + id + ", name=" + name + ", secret=<redacted>]"; }
    }

    private final Path vaultFile;
    private final Path settingsFile;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Credential> unlocked = new LinkedHashMap<>();
    private byte[] key;
    private byte[] salt;
    private String clientId = "";

    public AccountVault(Path gameDirectory) {
        Objects.requireNonNull(gameDirectory);
        Path directory = gameDirectory.resolve("basalt");
        vaultFile = directory.resolve("accounts.vault");
        settingsFile = directory.resolve("account-auth.json");
        clientId = readClientId();
    }

    public static AccountVault get() {
        AccountVault current = instance;
        if (current != null) return current;
        synchronized (AccountVault.class) {
            if (instance == null) instance = new AccountVault(defaultDirectory());
            return instance;
        }
    }

    public synchronized String clientId() { return clientId; }

    public synchronized void setClientId(String value) {
        String validated = validateClientId(value);
        JsonObject settings = new JsonObject();
        settings.addProperty("version", FORMAT);
        settings.addProperty("clientId", validated);
        try {
            JsonFileStore.write(settingsFile, settings, true);
            clientId = validated;
        } catch (Exception ignored) {
            throw new IllegalStateException("无法保存 Microsoft 应用 Client ID。");
        }
    }

    public synchronized boolean exists() { return Files.isRegularFile(vaultFile); }
    public synchronized boolean isUnlocked() { return key != null; }

    public synchronized List<AccountMetadata> metadata() {
        if (!exists()) return List.of();
        try {
            JsonArray array = readEnvelope().getAsJsonArray("accounts");
            List<AccountMetadata> result = new ArrayList<>();
            for (JsonElement value : array) {
                JsonObject account = value.getAsJsonObject();
                result.add(new AccountMetadata(UUID.fromString(account.get("id").getAsString()),
                        minecraftName(account.get("name").getAsString())));
            }
            return List.copyOf(result);
        } catch (RuntimeException | java.io.IOException ignored) {
            return List.of();
        }
    }

    /** Creates a new encrypted vault. The supplied password is never retained. */
    public synchronized void create(String applicationId, char[] password) {
        try {
            if (exists()) throw new IllegalStateException("微软账号库已存在，请先解锁。");
            setClientId(applicationId);
            validatePassword(password);
            salt = new byte[SALT_BYTES];
            random.nextBytes(salt);
            key = derive(password, salt);
            unlocked.clear();
            try {
                writeEnvelope();
            } catch (RuntimeException failure) {
                clearKey();
                throw failure;
            }
        } finally {
            if (password != null) java.util.Arrays.fill(password, '\0');
        }
    }

    /** Unlocks the vault in memory; the password and key are not written to disk. */
    public synchronized void unlock(char[] password) {
        byte[] candidateKey = null;
        try {
            validatePassword(password);
            final JsonObject envelope = readEnvelope();
            byte[] loadedSalt = decode(envelope.get("salt").getAsString(), SALT_BYTES);
            if (loadedSalt.length != SALT_BYTES) throw new IllegalArgumentException("微软账号库格式无效。");
            byte[] nonce = decode(envelope.get("nonce").getAsString(), NONCE_BYTES);
            if (nonce.length != NONCE_BYTES) throw new IllegalArgumentException("微软账号库格式无效。");
            byte[] ciphertext = decode(envelope.get("ciphertext").getAsString(), MAX_VAULT_BYTES);
            candidateKey = derive(password, loadedSalt);
            byte[] plaintext;
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(candidateKey, "AES"), new GCMParameterSpec(128, nonce));
                cipher.updateAAD(metadataAad(envelope));
                plaintext = cipher.doFinal(ciphertext);
            } catch (AEADBadTagException wrongPassword) {
                java.util.Arrays.fill(candidateKey, (byte) 0);
                candidateKey = null;
                throw new IllegalArgumentException("微软账号库密码错误，或账号库已损坏。");
            }
            Map<UUID, Credential> parsed;
            try {
                parsed = parseAccounts(plaintext, envelope.getAsJsonArray("accounts"));
            } finally {
                java.util.Arrays.fill(plaintext, (byte) 0);
            }
            clearKey();
            key = candidateKey;
            candidateKey = null;
            salt = loadedSalt;
            unlocked.clear();
            unlocked.putAll(parsed);
        } catch (IllegalArgumentException safeFailure) {
            throw safeFailure;
        } catch (Exception ignored) {
            throw new IllegalArgumentException("无法读取微软账号库；文件未被修改。 ");
        } finally {
            if (candidateKey != null) java.util.Arrays.fill(candidateKey, (byte) 0);
            if (password != null) java.util.Arrays.fill(password, '\0');
        }
    }

    public synchronized Credential credential(UUID id) {
        return key == null ? null : unlocked.get(id);
    }

    public synchronized void add(UUID id, String name, String applicationId, String refreshToken) {
        requireUnlocked();
        if (unlocked.size() >= MAX_ACCOUNTS) throw new IllegalStateException("微软账号库已达 32 个账号上限。");
        String validatedName = minecraftName(name);
        String validatedClient = validateClientId(applicationId);
        String validatedRefresh = validateRefreshToken(refreshToken);
        UUID validatedId = Objects.requireNonNull(id);
        for (Credential account : unlocked.values()) {
            if (account.id().equals(validatedId) || account.name().equalsIgnoreCase(validatedName)) {
                throw new IllegalArgumentException("该 Microsoft 账号已在账号列表中。");
            }
        }
        unlocked.put(validatedId, new Credential(validatedId, validatedName, validatedClient, validatedRefresh));
        try {
            writeEnvelope();
        } catch (RuntimeException failure) {
            unlocked.remove(validatedId);
            throw failure;
        }
    }

    public synchronized void update(UUID id, String name, String applicationId, String refreshToken) {
        requireUnlocked();
        if (!unlocked.containsKey(id)) throw new IllegalArgumentException("该账号不在微软账号库中。");
        String validatedName = minecraftName(name);
        String validatedClient = validateClientId(applicationId);
        String validatedRefresh = validateRefreshToken(refreshToken);
        for (Credential account : unlocked.values()) {
            if (!account.id().equals(id) && account.name().equalsIgnoreCase(validatedName)) {
                throw new IllegalArgumentException("账号资料与现有账号重复。");
            }
        }
        Credential previous = unlocked.put(id, new Credential(id, validatedName, validatedClient, validatedRefresh));
        try {
            writeEnvelope();
        } catch (RuntimeException failure) {
            unlocked.put(id, previous);
            throw failure;
        }
    }

    public synchronized void remove(UUID id) {
        requireUnlocked();
        Credential removed = unlocked.remove(id);
        if (removed == null) return;
        try {
            writeEnvelope();
        } catch (RuntimeException failure) {
            unlocked.put(id, removed);
            throw failure;
        }
    }

    public synchronized boolean isRemovable(UUID id) { return key != null && unlocked.containsKey(id); }

    public synchronized void lock() {
        clearKey();
        unlocked.clear();
    }

    private JsonObject readEnvelope() throws java.io.IOException {
        if (Files.size(vaultFile) > MAX_VAULT_BYTES) throw new java.io.IOException("Vault exceeds size limit");
        JsonObject envelope = JsonFileStore.read(vaultFile);
        if (!envelope.has("version") || envelope.get("version").getAsInt() != FORMAT
                || !envelope.has("accounts") || !envelope.get("accounts").isJsonArray()
                || !envelope.has("salt") || !envelope.has("nonce") || !envelope.has("ciphertext")) {
            throw new java.io.IOException("Invalid vault envelope");
        }
        if (envelope.getAsJsonArray("accounts").size() > MAX_ACCOUNTS) throw new java.io.IOException("Account limit exceeded");
        return envelope;
    }

    private void writeEnvelope() {
        requireUnlocked();
        JsonArray metadata = new JsonArray();
        JsonArray secrets = new JsonArray();
        for (Credential account : unlocked.values()) {
            JsonObject publicEntry = new JsonObject();
            publicEntry.addProperty("id", account.id().toString());
            publicEntry.addProperty("name", account.name());
            metadata.add(publicEntry);

            JsonObject secret = new JsonObject();
            secret.addProperty("id", account.id().toString());
            secret.addProperty("name", account.name());
            secret.addProperty("clientId", account.clientId());
            secret.addProperty("refreshToken", account.refreshToken());
            secrets.add(secret);
        }
        JsonObject envelope = new JsonObject();
        envelope.addProperty("version", FORMAT);
        envelope.add("accounts", metadata);
        envelope.addProperty("salt", Base64.getEncoder().encodeToString(salt));
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(metadataAad(envelope));
            envelope.addProperty("nonce", Base64.getEncoder().encodeToString(nonce));
            envelope.addProperty("ciphertext", Base64.getEncoder().encodeToString(cipher.doFinal(secrets.toString().getBytes(StandardCharsets.UTF_8))));
            JsonFileStore.write(vaultFile, envelope, true);
        } catch (Exception ignored) {
            throw new IllegalStateException("无法安全保存微软账号库；内存中的账号仍可在本次游戏使用。");
        }
    }

    private static Map<UUID, Credential> parseAccounts(byte[] plaintext, JsonArray metadata) throws Exception {
        JsonElement parsed = com.google.gson.JsonParser.parseString(new String(plaintext, StandardCharsets.UTF_8));
        if (!parsed.isJsonArray()) throw new IllegalArgumentException();
        JsonArray secrets = parsed.getAsJsonArray();
        if (secrets.size() != metadata.size() || secrets.size() > MAX_ACCOUNTS) throw new IllegalArgumentException();
        Map<UUID, Credential> result = new LinkedHashMap<>();
        for (int i = 0; i < secrets.size(); i++) {
            JsonObject secret = secrets.get(i).getAsJsonObject();
            JsonObject publicEntry = metadata.get(i).getAsJsonObject();
            UUID id = UUID.fromString(secret.get("id").getAsString());
            String name = minecraftName(secret.get("name").getAsString());
            if (!id.toString().equals(publicEntry.get("id").getAsString())
                    || !name.equals(publicEntry.get("name").getAsString())) throw new IllegalArgumentException();
            Credential account = new Credential(id, name, validateClientId(secret.get("clientId").getAsString()),
                    validateRefreshToken(secret.get("refreshToken").getAsString()));
            if (result.putIfAbsent(id, account) != null) throw new IllegalArgumentException();
        }
        return result;
    }

    private static byte[] metadataAad(JsonObject envelope) {
        StringBuilder aad = new StringBuilder("Basalt Microsoft account vault v1\n");
        for (JsonElement item : envelope.getAsJsonArray("accounts")) {
            JsonObject entry = item.getAsJsonObject();
            aad.append(entry.get("id").getAsString()).append('\n').append(entry.get("name").getAsString()).append('\n');
        }
        return aad.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String readClientId() {
        if (Files.notExists(settingsFile)) return "";
        try {
            JsonObject settings = JsonFileStore.read(settingsFile);
            return validateClientId(settings.get("clientId").getAsString());
        } catch (Exception ignored) {
            return "";
        }
    }

    private static byte[] derive(char[] password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, KDF_ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ignored) {
            throw new IllegalStateException("当前 Java 环境不支持账号库加密。");
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(password, '\0');
        }
    }

    private static byte[] decode(String value, int maxBytes) {
        try {
            byte[] decoded = Base64.getDecoder().decode(value);
            if (decoded.length == 0 || decoded.length > maxBytes) throw new IllegalArgumentException();
            return decoded;
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("微软账号库格式无效。");
        }
    }

    public static String validateClientId(String value) {
        if (value == null) throw new IllegalArgumentException("请输入 Microsoft 应用 Client ID。");
        String normalized = value.strip();
        if (!normalized.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("Microsoft 应用 Client ID 必须是 UUID。");
        }
        try { return UUID.fromString(normalized).toString(); }
        catch (RuntimeException ignored) { throw new IllegalArgumentException("Microsoft 应用 Client ID 必须是 UUID。"); }
    }

    private static String minecraftName(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalArgumentException("Minecraft 玩家名称无效。");
        return value;
    }

    private static String validateRefreshToken(String value) {
        if (value == null || value.isBlank() || value.length() > 16_384 || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Microsoft 续期凭据格式无效。");
        }
        return value;
    }

    private static void validatePassword(char[] password) {
        if (password == null || password.length < 12 || password.length > 256) {
            throw new IllegalArgumentException("账号库密码请设置为 12–256 个字符。");
        }
        for (char value : password) if (Character.isISOControl(value)) throw new IllegalArgumentException("账号库密码包含不支持的字符。");
    }

    private void requireUnlocked() {
        if (key == null) throw new IllegalStateException("请先解锁 Microsoft 账号库。");
    }

    private void clearKey() {
        if (key != null) java.util.Arrays.fill(key, (byte) 0);
        key = null;
        salt = null;
    }

    private static Path defaultDirectory() {
        return BasaltClient.PLATFORM == null ? Path.of(System.getProperty("user.dir")) : BasaltClient.PLATFORM.getGameDir();
    }
}
