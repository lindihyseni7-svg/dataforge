package online.arlindhyseni.dataforge.data;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Encrypts the passwords of sources with AES-GCM. The key is only in the settings of the server, so a copy of the database is not enough to read them. */
@Component
public class Secrets {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKeySpec key;

    Secrets(@Value("${dataforge.secrets-key}") String text) {
        try {
            key = text.isBlank() ? null : new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)), "AES");
        } catch (GeneralSecurityException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Without a key nothing is kept: the password is used once and then forgotten. */
    public boolean canKeep() { return key != null; }

    public byte[] lock(String secret) {
        if (secret == null || secret.isEmpty() || key == null) return null;
        var start = new byte[12];
        RANDOM.nextBytes(start);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, start));
            var locked = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            var result = Arrays.copyOf(start, start.length + locked.length);
            System.arraycopy(locked, 0, result, start.length, locked.length);
            return result;
        } catch (GeneralSecurityException impossible) { throw new IllegalStateException(impossible); }
    }

    public String open(byte[] locked) {
        if (locked == null) return null;
        if (key == null) throw Problem.badInput("The server has no key any more to read the saved password.");
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, locked, 0, 12));
            return new String(cipher.doFinal(locked, 12, locked.length - 12), StandardCharsets.UTF_8);
        } catch (AEADBadTagException otherKey) {
            throw Problem.badInput("The key of the server has changed. Make this dataset again with its password.");
        } catch (GeneralSecurityException impossible) { throw new IllegalStateException(impossible); }
    }
}
