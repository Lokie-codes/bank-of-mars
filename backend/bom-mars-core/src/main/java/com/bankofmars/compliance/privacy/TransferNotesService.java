package com.bankofmars.compliance.privacy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * GDPR-friendly separation of erasable customer notes (ADR-010):
 * encrypted at rest with AES-256-GCM; erasable via NULLing {@code note_enc} without mutating
 * immutable {@code transfers} or {@code ledger_entries}.
 */
@Service
public class TransferNotesService {

    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final SecretKey devKey;

    public TransferNotesService(JdbcClient jdbc) {
        this.jdbc = jdbc;
        try {
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(256);
            this.devKey = kg.generateKey();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize AES key for transfer_notes", e);
        }
    }

    public void saveEncryptedNote(UUID transferId, String plaintextNote, Instant now) {
        if (plaintextNote == null || plaintextNote.isBlank()) {
            return;
        }
        byte[] enc = encrypt(plaintextNote);
        jdbc.sql("""
                        INSERT INTO transfer_notes (transfer_id, note_enc, created_at)
                        VALUES (:tid, :enc, :now)
                        ON CONFLICT (transfer_id) DO UPDATE SET note_enc = EXCLUDED.note_enc
                        """)
                .param("tid", transferId)
                .param("enc", enc)
                .param("now", Timestamp.from(now))
                .update();
    }

    public Optional<String> readDecryptedNote(UUID transferId) {
        return jdbc.sql("SELECT note_enc FROM transfer_notes WHERE transfer_id = :tid AND erased_at IS NULL")
                .param("tid", transferId)
                .query(byte[].class)
                .optional()
                .map(this::decrypt);
    }

    public void eraseNote(UUID transferId, Instant now) {
        jdbc.sql("UPDATE transfer_notes SET note_enc = NULL, erased_at = :now WHERE transfer_id = :tid")
                .param("now", Timestamp.from(now))
                .param("tid", transferId)
                .update();
    }

    private byte[] encrypt(String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_LEN];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, devKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt transfer note", e);
        }
    }

    private String decrypt(byte[] data) {
        try {
            byte[] iv = new byte[GCM_IV_LEN];
            byte[] ct = new byte[data.length - GCM_IV_LEN];
            System.arraycopy(data, 0, iv, 0, iv.length);
            System.arraycopy(data, GCM_IV_LEN, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, devKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to decrypt transfer note", e);
        }
    }
}
