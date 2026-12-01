package io.github.projectopenubl.xhandler.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Files in a directory: the installation's in development and tests, or a domain's own (pulpcore's
 * FileSystem backend: {@code location}, file and directory permission modes).
 */
public class FilesystemFileStore implements FileStore {

    private final Path root;
    private final Integer fileMode;
    private final Integer directoryMode;

    public FilesystemFileStore(Path root) {
        this(root, null, null);
    }

    public FilesystemFileStore(Path root, Integer fileMode, Integer directoryMode) {
        this.root = root;
        this.fileMode = fileMode;
        this.directoryMode = directoryMode;
    }

    /** Proves the directory can hold files (pulpcore builds the backend to validate it). */
    public void check() {
        try {
            Files.createDirectories(root);
            Path probe = Files.createTempFile(root, ".check", null);
            Files.delete(probe);
        } catch (IOException | RuntimeException e) {
            throw new S3FileStore.StorageException("the directory can't be written: " + e.getMessage());
        }
    }

    private void mode(Path path, Integer mode) {
        if (mode == null) {
            return;
        }
        try {
            java.util.Set<java.nio.file.attribute.PosixFilePermission> perms = java.util.EnumSet.noneOf(java.nio.file.attribute.PosixFilePermission.class);
            java.nio.file.attribute.PosixFilePermission[] order = {
                java.nio.file.attribute.PosixFilePermission.OTHERS_EXECUTE, java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE,
                java.nio.file.attribute.PosixFilePermission.OTHERS_READ, java.nio.file.attribute.PosixFilePermission.GROUP_EXECUTE,
                java.nio.file.attribute.PosixFilePermission.GROUP_WRITE, java.nio.file.attribute.PosixFilePermission.GROUP_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                java.nio.file.attribute.PosixFilePermission.OWNER_READ};
            for (int bit = 0; bit < order.length; bit++) {
                if ((mode & (1 << bit)) != 0) {
                    perms.add(order[bit]);
                }
            }
            Files.setPosixFilePermissions(path, perms);
        } catch (IOException | UnsupportedOperationException e) {
            // Best effort, as Django's FileSystemStorage on systems without POSIX modes
        }
    }

    @Override
    public Stored put(UUID domainId, byte[] content) {
        String sha256 = FileStore.sha256(content);
        String key = FileStore.keyOf(domainId, sha256);
        Path target = path(key);
        try {
            if (!Files.exists(target)) {
                Files.createDirectories(target.getParent());
                mode(target.getParent(), directoryMode);
                Path temp = Files.createTempFile(target.getParent(), ".upload", null);
                Files.write(temp, content);
                mode(temp, fileMode);
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (FileAlreadyExistsException | AtomicMoveNotSupportedException e) {
                    Files.deleteIfExists(temp);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Stored(key, sha256, content.length);
    }

    @Override
    public byte[] get(String key) {
        try {
            return Files.readAllBytes(path(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public java.util.Optional<java.time.Instant> lastModified(String key) {
        try {
            return java.util.Optional.of(Files.getLastModifiedTime(path(key)).toInstant());
        } catch (IOException e) {
            return java.util.Optional.empty();
        }
    }

    @Override
    public java.util.List<String> list(String prefix) {
        if (!prefix.matches("domain/[0-9a-f-]{36}/")) {
            throw new IllegalArgumentException("invalid storage prefix");
        }
        Path dir = root.resolve(prefix).normalize();
        if (!Files.isDirectory(dir)) {
            return java.util.List.of();
        }
        try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).filter(f -> !f.getFileName().toString().startsWith(".upload"))
                    .map(f -> root.relativize(f).toString().replace('\\', '/')).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(path(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean healthy() {
        return Files.isWritable(root) || !Files.exists(root);
    }

    private Path path(String key) {
        if (!key.matches("domain/[0-9a-f-]{36}/[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid storage key");
        }
        return root.resolve(key);
    }
}
