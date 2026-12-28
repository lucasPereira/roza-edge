package br.dev.lucas.roza.backend;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.UNSUPPORTED_MEDIA_TYPE;

import br.dev.lucas.roza.LoadedProject;
import br.dev.lucas.roza.backend.LoadingResult.IndexedFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

final class ProjectFiles {
    private static final int PREVIEW_LIMIT = 2 * 1024 * 1024;

    private ProjectFiles() {}

    static void upload(Path root, List<String> paths, List<MultipartFile> files, LoadingProgress progress)
            throws IOException {
        if (files.size() != paths.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "Each file needs a relative path.");
        }
        for (int i = 0; i < files.size(); i++) {
            Path target = root.resolve(relativePath(paths.get(i)));
            MultipartFile part = files.get(i);
            try {
                Files.createDirectories(target.getParent());
                try (InputStream in = part.getInputStream();
                        OutputStream out = Files.newOutputStream(target, CREATE_NEW)) {
                    if (in.transferTo(out) != part.getSize()) {
                        throw new IOException("Incomplete file transfer.");
                    }
                }
            } catch (FileAlreadyExistsException exception) {
                throw new ResponseStatusException(
                        BAD_REQUEST, "File paths must be unique and cannot conflict with directories.");
            }
            progress.update("Saving uploaded files", i + 1L, (long) files.size());
        }
    }

    private static Path relativePath(String name) {
        if (name != null && !name.isEmpty() && !name.contains("\\") && !name.matches("^[A-Za-z]:.*")) {
            try {
                Path path = Path.of(name);
                if (!path.isAbsolute()
                        && !path.startsWith("..")
                        && !path.normalize().toString().isEmpty()
                        && portable(path.normalize()).equals(name)) {
                    return path;
                }
            } catch (InvalidPathException exception) {
                throw new ResponseStatusException(BAD_REQUEST, "Invalid characters in file path.");
            }
        }
        throw new ResponseStatusException(BAD_REQUEST, "Expected a project-relative file path.");
    }

    static LoadingResult index(LoadedProject project, ProjectSource source, LoadingProgress progress)
            throws IOException {
        long count = project.files().size();
        List<IndexedFile> files = new ArrayList<>();
        MessageDigest digest = sha256();
        progress.update("Hashing files", 0L, count);
        for (Path relative : project.files().stream().sorted().toList()) {
            Path file = project.root().resolve(relative);
            if (Files.isSymbolicLink(file)) {
                digest.update(Files.readSymbolicLink(file).toString().getBytes(StandardCharsets.UTF_8));
            } else {
                try (InputStream in = new DigestInputStream(Files.newInputStream(file, NOFOLLOW_LINKS), digest)) {
                    in.transferTo(OutputStream.nullOutputStream());
                }
            }
            files.add(new IndexedFile(portable(relative), HexFormat.of().formatHex(digest.digest())));
            progress.update("Hashing files", (long) files.size(), count);
        }
        return new LoadingResult(1, progress.completionTime(), source, files);
    }

    private static String portable(Path path) {
        return path.toString().replace(path.getFileSystem().getSeparator(), "/");
    }

    static String preview(LoadedProject project, String name) throws IOException {
        Path relative = relativePath(name);
        if (!project.files().contains(relative)) {
            throw new ResponseStatusException(NOT_FOUND, "File is not in the loaded project.");
        }
        Path path = project.root();
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(NOT_FOUND, "Project directory is missing.");
        }
        for (Path component : relative) {
            path = path.resolve(component);
            if (Files.isSymbolicLink(path)) {
                throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE, "Symbolic links cannot be previewed.");
            }
        }
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(NOT_FOUND, "File is missing.");
        }
        try (InputStream in = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(PREVIEW_LIMIT + 1);
            if (bytes.length > PREVIEW_LIMIT) {
                throw new ResponseStatusException(
                        UNSUPPORTED_MEDIA_TYPE, "Preview is available for files up to 2 MiB.");
            }
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            if (text.indexOf(0) < 0) {
                return text;
            }
        } catch (CharacterCodingException exception) {
            throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE, "Only UTF-8 text files can be previewed.");
        }
        throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE, "Binary files cannot be previewed.");
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
