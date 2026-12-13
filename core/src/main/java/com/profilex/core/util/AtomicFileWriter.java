package com.profilex.core.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Performs safe, crash-resilient file writes using temp files, channel force,
 * and atomic move with recoverable fallback copies.
 */
public final class AtomicFileWriter {

    private AtomicFileWriter() {}

    public static void writeUtf8(Path target, String content) throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(content, "content");
        writeBytes(target, content.getBytes(StandardCharsets.UTF_8));
    }

    public static void writeBytes(Path target, byte[] bytes) throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(bytes, "bytes");

        Path normalized = target.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        String fileName = normalized.getFileName().toString();
        Path tempFile = normalized.resolveSibling(fileName + ".tmp");
        Path backupCopy = normalized.resolveSibling(fileName + ".bak");

        try {
            try (FileChannel channel = FileChannel.open(
                    tempFile,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE)) {
                ByteBuffer buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(true);
            }

            try {
                Files.move(tempFile, normalized, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                if (Files.exists(normalized)) {
                    Files.copy(normalized, backupCopy, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(backupCopy);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // Keep original exception primary
            }
            throw e;
        }
    }

    /**
     * Recovers a target file if a previous non-atomic replacement left a .bak file
     * and removed the primary file, or cleans up stale .tmp files.
     */
    public static RecoveryOutcome recoverIfNeeded(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        Path tempFile = normalized.resolveSibling(normalized.getFileName() + ".tmp");
        Path backupCopy = normalized.resolveSibling(normalized.getFileName() + ".bak");

        boolean cleanedTemp = Files.deleteIfExists(tempFile);
        boolean restoredFromBak = false;
        if (!Files.exists(normalized) && Files.exists(backupCopy)) {
            Files.move(backupCopy, normalized, StandardCopyOption.REPLACE_EXISTING);
            restoredFromBak = true;
        } else {
            Files.deleteIfExists(backupCopy);
        }
        return new RecoveryOutcome(cleanedTemp, restoredFromBak);
    }

    public record RecoveryOutcome(boolean cleanedTempFile, boolean restoredFromBackupCopy) {
        public boolean anyAction() {
            return cleanedTempFile || restoredFromBackupCopy;
        }
    }
}
