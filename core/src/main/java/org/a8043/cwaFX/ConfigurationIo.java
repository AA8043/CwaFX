package org.a8043.cwaFX;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static java.nio.file.attribute.PosixFilePermission.GROUP_WRITE;
import static java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE;

final class ConfigurationIo {
    private static final Set<OpenOption> READ_FILE = Set.of(READ, NOFOLLOW_LINKS);
    private static final Set<OpenOption> CREATE_FILE = Set.of(CREATE_NEW, WRITE, NOFOLLOW_LINKS);
    private static final FileAttribute<?> DIRECTORY_MODE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
    private static final FileAttribute<?> FILE_MODE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));

    private final Path base;
    private final Path relative;
    private final boolean shared;
    private final boolean posix;

    ConfigurationIo(Path base, Path relative, boolean shared) {
        this.base = base;
        this.relative = relative;
        this.shared = shared;
        posix = base.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    byte[] read() throws IOException {
        return inDirectory(false, (directory, name) -> {
            directory.requireRegularOrMissing(name);
            try (SeekableByteChannel channel = directory.open(name, READ_FILE)) {
                return Channels.newInputStream(channel).readAllBytes();
            }
        });
    }

    void backup(byte[] bytes, String suffix) throws IOException {
        inDirectory(false, (directory, name) -> {
            writeNew(directory, name.resolveSibling(name + suffix), bytes);
            return null;
        });
    }

    void replace(byte[] bytes) throws IOException {
        inDirectory(true, (directory, name) -> {
            directory.requireRegularOrMissing(name);
            Path temporary = name.resolveSibling(".cwafx-" + UUID.randomUUID() + ".tmp");
            writeNew(directory, temporary, bytes);
            try (TemporaryFile cleanup = new TemporaryFile(directory, temporary)) {
                directory.replace(temporary, name);
                cleanup.committed = true;
            }
            return null;
        });
    }

    boolean namesAlias(Path ancestor, Path first, Path second) throws IOException {
        Path parent;
        if (shared) {
            if (!ancestor.startsWith(base)) throw rejected("Shared settings directory must already exist: " + base);
            parent = ancestor;
        } else {
            parent = ancestor.startsWith(base) ? privateParent(ancestor, false) : ancestor.toRealPath();
        }
        String prefix = ".cwafx-" + UUID.randomUUID() + "-";
        Path marker = first.resolveSibling(prefix + first);
        Path alternate = second.resolveSibling(prefix + second);
        return inDirectory(parent, marker, (directory, name) -> {
            writeNew(directory, name, new byte[0]);
            try (TemporaryFile cleanup = new TemporaryFile(directory, name)) {
                return directory.exists(alternate);
            }
        });
    }

    private void writeNew(Directory directory, Path name, byte[] bytes) throws IOException {
        SeekableByteChannel channel = directory.open(name, CREATE_FILE, fileAttributes());
        try (TemporaryFile cleanup = new TemporaryFile(directory, name)) {
            try (channel) {
                write(channel, bytes);
            }
            cleanup.committed = true;
        }
    }

    private static void write(SeekableByteChannel channel, byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) channel.write(buffer);
    }

    private FileAttribute<?>[] fileAttributes() {
        return posix ? new FileAttribute<?>[]{FILE_MODE} : new FileAttribute<?>[0];
    }

    private <T> T inDirectory(boolean create, FileOperation<T> action) throws IOException {
        Path parent = base.resolve(relative).getParent();
        return inDirectory(shared ? parent : privateParent(parent, create), relative.getFileName(), action);
    }

    private <T> T inDirectory(Path parent, Path name, FileOperation<T> action) throws IOException {
        if (posix || shared) {
            try (DirectoryStream<Path> root = Files.newDirectoryStream(parent.getRoot())) {
                if (root instanceof SecureDirectoryStream<Path> secure) {
                    return inSecureDirectory(secure, parent, name, action);
                }
            }
        }
        if (shared) throw rejected("Shared settings require secure directory handles: " + base);
        return action.run(new Directory(parent, null), name);
    }

    private <T> T inSecureDirectory(SecureDirectoryStream<Path> root, Path path, Path name, FileOperation<T> action)
        throws IOException {
        SecureDirectoryStream<Path> current = root;
        try {
            Path traversed = path.getRoot();
            for (Path component : path) {
                traversed = traversed.resolve(component);
                BasicFileAttributes attributes;
                try {
                    attributes = current.getFileAttributeView(component, BasicFileAttributeView.class, NOFOLLOW_LINKS)
                        .readAttributes();
                } catch (NoSuchFileException missing) {
                    if (!shared) throw missing;
                    throw rejected("Shared settings directory must already exist: " + traversed, missing);
                }
                if (!attributes.isDirectory()) throw rejected("Expected an ordinary configuration directory: " + traversed);
                SecureDirectoryStream<Path> child;
                try {
                    child = current.newDirectoryStream(component, NOFOLLOW_LINKS);
                } catch (IOException failure) {
                    throw rejected("Cannot open configuration directory: " + traversed, failure);
                }
                SecureDirectoryStream<Path> previous = current;
                current = child;
                if (previous != root) previous.close();
            }
            return action.run(new Directory(path, current), name);
        } finally {
            if (current != root) current.close();
        }
    }

    private Path privateParent(Path targetParent, boolean create) throws IOException {
        FileAttribute<?>[] attributes = posix ? new FileAttribute<?>[]{DIRECTORY_MODE} : new FileAttribute<?>[0];
        if (create && Files.notExists(base, NOFOLLOW_LINKS)) Files.createDirectories(base, attributes);
        Path parent = base.toRealPath();
        requirePrivateDirectory(parent);
        if (!base.equals(targetParent)) {
            for (Path component : base.relativize(targetParent)) {
                parent = parent.resolve(component);
                if (create) {
                    try {
                        Files.createDirectory(parent, attributes);
                    } catch (FileAlreadyExistsException existing) {
                        requirePrivateDirectory(parent);
                    }
                } else {
                    requirePrivateDirectory(parent);
                }
            }
        }
        return parent;
    }

    private void requirePrivateDirectory(Path path) throws IOException {
        BasicFileAttributes attributes = posix
            ? Files.readAttributes(path, PosixFileAttributes.class, NOFOLLOW_LINKS)
            : Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attributes.isDirectory() || !path.toRealPath().equals(path)) {
            throw rejected("Expected an ordinary configuration directory: " + path);
        }
        if (attributes instanceof PosixFileAttributes access) {
            var owner = path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
            if (!access.owner().equals(owner) || access.permissions().contains(GROUP_WRITE) || access.permissions().contains(OTHERS_WRITE)) {
                throw rejected("Configuration directory must be owned and writable only by the application user: " + path);
            }
        }
    }

    private static RejectedPath rejected(String message) {
        return rejected(message, null);
    }

    private static RejectedPath rejected(String message, IOException cause) {
        return new RejectedPath(message, cause);
    }

    static final class RejectedPath extends IOException {
        private RejectedPath(String message, IOException cause) {
            super(message, cause);
        }
    }

    private interface FileOperation<T> {
        T run(Directory directory, Path name) throws IOException;
    }

    private record Directory(Path path, SecureDirectoryStream<Path> secure) {
        private BasicFileAttributes attributes(Path name) throws IOException {
            return secure == null
                ? Files.readAttributes(path.resolve(name), BasicFileAttributes.class, NOFOLLOW_LINKS)
                : secure.getFileAttributeView(name, BasicFileAttributeView.class, NOFOLLOW_LINKS).readAttributes();
        }

        boolean exists(Path name) throws IOException {
            try {
                attributes(name);
                return true;
            } catch (NoSuchFileException missing) {
                return false;
            }
        }

        void requireRegularOrMissing(Path name) throws IOException {
            try {
                if (!attributes(name).isRegularFile()
                    || (secure == null && !path.resolve(name).toRealPath().equals(path.resolve(name)))) {
                    throw rejected("Expected an ordinary configuration file: " + path.resolve(name));
                }
            } catch (NoSuchFileException missing) {
                return;
            }
        }

        SeekableByteChannel open(Path name, Set<OpenOption> options, FileAttribute<?>... attributes) throws IOException {
            return secure == null ? Files.newByteChannel(path.resolve(name), options, attributes)
                : secure.newByteChannel(name, options, attributes);
        }

        void replace(Path source, Path target) throws IOException {
            if (secure != null) {
                secure.move(source, secure, target);
            } else {
                try {
                    Files.move(path.resolve(source), path.resolve(target), ATOMIC_MOVE, REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(path.resolve(source), path.resolve(target), REPLACE_EXISTING);
                }
            }
        }

        void deleteIfExists(Path name) throws IOException {
            if (secure == null) {
                Files.deleteIfExists(path.resolve(name));
            } else {
                try {
                    secure.deleteFile(name);
                } catch (NoSuchFileException missing) {
                    return;
                }
            }
        }
    }

    private static final class TemporaryFile implements AutoCloseable {
        private final Directory directory;
        private final Path name;
        private boolean committed;

        private TemporaryFile(Directory directory, Path name) {
            this.directory = directory;
            this.name = name;
        }

        @Override
        public void close() throws IOException {
            if (!committed) directory.deleteIfExists(name);
        }
    }
}
