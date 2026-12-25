package org.roboyggdrasil.store.local;

import org.roboyggdrasil.core.FileRef;
import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.core.JsonCodec;
import org.roboyggdrasil.core.SourceManifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static org.roboyggdrasil.core.Job.ErrorCode.*;

public final class LocalStore {
    private final Path source;
    private final Path workspace;

    public LocalStore(Path sourceDirectory, Path workspaceDirectory) throws JobException {
        try {
            source = sourceDirectory.toRealPath();
            if (!Files.isDirectory(source) || !Files.isReadable(source)) {
                throw new IOException("源目录不可读");
            }
        } catch (IOException e) {
            throw new JobException(INPUT_UNREADABLE, "无法打开源目录", e);
        }
        try {
            // 在创建任何子目录前解析已有祖先，防止别名或符号链接将写入引到源内。
            Path requested = workspaceDirectory.toAbsolutePath().normalize();
            Path ancestor = requested;
            while (Files.notExists(ancestor, NOFOLLOW_LINKS)) {
                ancestor = ancestor.getParent();
            }
            Path resolved = ancestor.toRealPath().resolve(ancestor.relativize(requested));
            if (resolved.startsWith(source) || source.startsWith(resolved)) {
                throw new JobException(INVALID_REQUEST, "工作区与源目录不能嵌套", null);
            }
            workspace = Files.createDirectories(resolved).toRealPath();
        } catch (JobException e) {
            throw e;
        } catch (IOException e) {
            throw new JobException(OUTPUT_IO, "无法创建工作区", e);
        }
    }

    public Path cache() throws JobException {
        Path cache = workspace.resolve(".cache");
        try {
            Files.createDirectories(cache);
            if (!Files.isDirectory(cache, NOFOLLOW_LINKS)) {
                throw new IOException("缓存不能是符号链接");
            }
            return cache;
        } catch (IOException e) {
            throw new JobException(OUTPUT_IO, "缓存目录不可用", e);
        }
    }

    public Path sourceRoot() {
        return source;
    }

    public Path resolve(FileRef ref) throws JobException {
        return resolve(source, ref);
    }

    /** 只读打开已有清单无需创建工作区。允许引用缺失媒体。 */
    public static Path resolve(Path sourceRoot, FileRef ref) throws JobException {
        Path path = sourceRoot;
        for (Path part : Path.of(ref.path())) {
            path = path.resolve(part);
            if (Files.isSymbolicLink(path)) {
                throw new JobException(INPUT_UNREADABLE, "输入引用不能穿过符号链接", null);
            }
        }
        return path;
    }

    public Path publishManifest(String name, List<FileRef> files) throws JobException {
        if (files.isEmpty()) {
            throw new JobException(INVALID_REQUEST, "清单需要文件引用", null);
        }
        var manifest = new SourceManifest(source.toString(), files);
        for (var file : manifest.files()) {
            resolve(file);
        }
        return publish(name, List.of("manifest.json"), stage ->
                Files.writeString(stage.resolve("manifest.json"), JsonCodec.write(manifest)))
                .resolve("manifest.json");
    }

    public static SourceManifest readManifest(Path path) throws JobException {
        try {
            var manifest = JsonCodec.readManifest(Files.readString(path));
            if (!Path.of(manifest.sourceRoot()).isAbsolute()) {
                throw new IllegalArgumentException("需要绝对路径");
            }
            return manifest;
        } catch (IOException | IllegalArgumentException e) {
            throw new JobException(INPUT_UNREADABLE, "清单不可读", e);
        }
    }

    @FunctionalInterface
    public interface Writer {
        void write(Path stage) throws IOException;
    }

    /** 每次写入独占临时目录。调用方只在 stage 内写文件，返回前关闭所有输出。 */
    public Path publish(String name, List<String> requiredFiles, Writer writer) throws JobException {
        if (name.isBlank() || name.startsWith(".") || name.contains("/") || name.contains("\\")
                || name.contains(":") || name.indexOf('\0') >= 0 || requiredFiles.isEmpty()) {
            throw new JobException(INVALID_REQUEST, "需要单级结果目录名和必需文件列表", null);
        }
        var required = List.copyOf(requiredFiles);
        Path target;
        try {
            target = workspace.resolve(name);
        } catch (InvalidPathException e) {
            throw new JobException(INVALID_REQUEST, "结果目录名无效", e);
        }
        ensureAbsent(target);
        try {
            Path stage = Files.createTempDirectory(workspace, ".pending-");
            try {
                writer.write(stage);
                verify(stage, required);
                ensureAbsent(target);
                Files.move(stage, target, ATOMIC_MOVE);
                return target;
            } catch (IOException | RuntimeException | Error failure) {
                try {
                    discard(stage);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } catch (JobException e) {
            throw e;
        } catch (IOException e) {
            ensureAbsent(target);
            throw new JobException(OUTPUT_IO, "结果写入或发布失败", e);
        }
    }

    private static void discard(Path stage) throws IOException {
        try (var paths = Files.walk(stage)) {
            for (Path entry : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(entry);
            }
        }
    }

    private static void ensureAbsent(Path target) throws JobException {
        if (Files.exists(target, NOFOLLOW_LINKS)) {
            throw new JobException(OUTPUT_CONFLICT, "目标已存在", null);
        }
    }

    private static void verify(Path stage, List<String> requiredFiles) throws IOException {
        try (var paths = Files.walk(stage)) {
            if (paths.anyMatch(Files::isSymbolicLink)) {
                throw new JobException(OUTPUT_INVALID, "结果中不能包含符号链接", null);
            }
        }
        for (String file : requiredFiles) {
            Path relative = Path.of(file);
            Path output = stage.resolve(relative).normalize();
            if (relative.isAbsolute() || !output.startsWith(stage)
                    || !Files.isRegularFile(output, NOFOLLOW_LINKS) || Files.size(output) == 0) {
                throw new JobException(OUTPUT_INVALID, "必需的结果文件缺失、为空或越界", null);
            }
        }
    }
}
