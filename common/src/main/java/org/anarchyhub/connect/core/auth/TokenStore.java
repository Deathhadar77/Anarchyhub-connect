package org.anarchyhub.connect.core.auth;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Saves the active personal and clan tokens to disk.
 *
 * <h2>What the encryption here does and does not do</h2>
 * Tokens are sealed with AES-GCM under a key generated once per installation and kept in a
 * sibling file. This keeps the secret out of plain sight: config folders get copied into
 * modpack archives, synced to cloud drives and pasted into screenshots when somebody asks
 * for help, and none of those now leak a working credential.
 *
 * <p>It is <em>not</em> protection against someone who can read your files, because the key
 * sits next to the data and has to. Anything with access to both can recover the token. The
 * honest mitigation for a machine you do not trust is not to store a token on it, and the
 * honest response to a leak is to revoke the token in AnarchyHub's settings — treat it the
 * way you would a leaked password.
 *
 * <p>An operating-system credential store would be genuinely better and is the intended
 * upgrade; it needs a native binding this mod does not yet carry.
 */
public final class TokenStore {

    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int KEY_BITS = 256;

    private final Path tokenFile;
    private final Path keyFile;
    private final Map<TokenKind, Credential> loaded = new EnumMap<>(TokenKind.class);

    public TokenStore(Path configDirectory) {
        this.tokenFile = configDirectory.resolve("anarchyhub-tokens.dat");
        this.keyFile = configDirectory.resolve("anarchyhub-key.dat");
    }

    /** The file holding the sealed tokens, for the "where is this kept" line in Settings. */
    public Path tokenFile() {
        return tokenFile;
    }

    public Optional<Credential> get(TokenKind kind) {
        return Optional.ofNullable(loaded.get(kind));
    }

    public boolean has(TokenKind kind) {
        return loaded.containsKey(kind);
    }

    public void put(Credential credential) {
        loaded.put(credential.kind(), credential);
    }

    public void clear(TokenKind kind) {
        loaded.remove(kind);
    }

    public void clearAll() {
        loaded.clear();
    }

    /**
     * Reads whatever is on disk. A missing, corrupt or undecryptable file leaves the store
     * empty rather than failing: the recovery for an unreadable token is to paste a new one,
     * which the setup screen already offers, so there is nothing useful to report.
     */
    public void load() {
        loaded.clear();
        if (!Files.exists(tokenFile) || !Files.exists(keyFile)) {
            return;
        }
        try {
            SecretKey key = readKey();
            String json = decrypt(Files.readString(tokenFile, StandardCharsets.UTF_8), key);
            JsonObject root = Json.parseObject(json);
            for (TokenKind kind : TokenKind.values()) {
                String raw = Json.string(root, kind.name());
                if (raw != null && !raw.isBlank()) {
                    loaded.put(kind, Credential.ofStored(raw, kind));
                }
            }
        } catch (Exception e) {
            // Deliberately swallowed and deliberately not logged: the exception message on a
            // decryption failure can carry fragments of what it was decrypting.
            loaded.clear();
        }
    }

    /** Writes the current tokens. Returns a problem sentence, or null when it worked. */
    public String save() {
        try {
            Files.createDirectories(tokenFile.getParent());
            if (loaded.isEmpty()) {
                Files.deleteIfExists(tokenFile);
                return null;
            }
            JsonObject root = new JsonObject();
            loaded.forEach((kind, credential) -> root.addProperty(kind.name(), credential.secret()));
            SecretKey key = readOrCreateKey();
            Files.writeString(tokenFile, encrypt(root.toString(), key), StandardCharsets.UTF_8);
            restrictPermissions(tokenFile);
            return null;
        } catch (Exception e) {
            // Safe to surface: this is a filesystem problem, and the message names no secret.
            return "Could not save the token: " + e.getClass().getSimpleName();
        }
    }

    /** Removes both the sealed tokens and the key, for "log out and forget me". */
    public String forget() {
        loaded.clear();
        try {
            Files.deleteIfExists(tokenFile);
            Files.deleteIfExists(keyFile);
            return null;
        } catch (IOException e) {
            return "Could not delete the saved token file.";
        }
    }

    private SecretKey readOrCreateKey() throws Exception {
        if (Files.exists(keyFile)) {
            return readKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(KEY_BITS);
        SecretKey key = generator.generateKey();
        Files.createDirectories(keyFile.getParent());
        Files.writeString(keyFile, Base64.getEncoder().encodeToString(key.getEncoded()),
                StandardCharsets.UTF_8);
        restrictPermissions(keyFile);
        return key;
    }

    private SecretKey readKey() throws IOException {
        byte[] raw = Base64.getDecoder().decode(
                Files.readString(keyFile, StandardCharsets.UTF_8).trim());
        return new SecretKeySpec(raw, "AES");
    }

    private static String encrypt(String plaintext, SecretKey key) throws Exception {
        byte[] iv = new byte[IV_BYTES];
        SecureRandom.getInstanceStrong().nextBytes(iv);
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

        byte[] combined = new byte[iv.length + sealed.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(sealed, 0, combined, iv.length, sealed.length);
        return Base64.getEncoder().encodeToString(combined);
    }

    private static String decrypt(String encoded, SecretKey key) throws Exception {
        byte[] combined = Base64.getDecoder().decode(encoded.trim());
        byte[] iv = new byte[IV_BYTES];
        System.arraycopy(combined, 0, iv, 0, IV_BYTES);

        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] plain = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
        return new String(plain, StandardCharsets.UTF_8);
    }

    /**
     * Narrows the file to the current user where the filesystem supports it. Best effort:
     * on a FAT volume there is nothing to set, which is not a reason to refuse to save.
     */
    private static void restrictPermissions(Path path) {
        try {
            java.io.File file = path.toFile();
            file.setReadable(false, false);
            file.setWritable(false, false);
            file.setReadable(true, true);
            file.setWritable(true, true);
        } catch (RuntimeException ignored) {
            // Nothing to do; the file is still written.
        }
    }
}
