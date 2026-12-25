package org.roboyggdrasil.store.local;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.roboyggdrasil.core.FileRef;
import org.roboyggdrasil.core.JobException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.roboyggdrasil.core.Job.ErrorCode.*;

class LocalStoreTest {
    @TempDir Path root;
    private Path source;
    private Path workspace;
    private LocalStore store;
    private static final List<String> REQUIRED = List.of("report.json");

    @BeforeEach
    void setup() throws IOException {
        source = Files.createDirectory(root.resolve("input data")).toRealPath();
        Files.writeString(source.resolve("data.parquet"), "original");
        workspace = root.toRealPath().resolve("runs");
        store = new LocalStore(source, workspace);
    }

    @Test
    void manifestOnlyReferencesInputEvenWhenMoved() throws IOException {
        var refs = List.of(new FileRef("data.parquet", "a"), new FileRef("videos/missing.mp4", "b"));
        var path = store.publishManifest("import", refs);
        try (var files = Files.list(path.getParent())) {
            assertEquals(List.of(path), files.toList());
        }
        var moved = Files.move(path, root.resolve("moved.json"));
        var manifest = LocalStore.readManifest(moved);
        assertEquals(refs, manifest.files());
        var reopened = new LocalStore(Path.of(manifest.sourceRoot()), workspace);
        assertEquals("original", Files.readString(reopened.resolve(manifest.files().getFirst())));
        assertEquals(source.resolve("videos/missing.mp4"), reopened.resolve(manifest.files().getLast()));
        assertTrue(Files.isDirectory(store.cache()));
        assertFalse(store.cache().startsWith(source));
    }

    @Test
    void inputAndWorkspaceCannotOverlap() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> new FileRef("../other", "v"));
        assertThrows(IllegalArgumentException.class, () -> new FileRef("/other", "v"));
        assertEquals(INVALID_REQUEST, assertThrows(JobException.class,
                () -> new LocalStore(source, source.resolve("out/cache"))).result().code());
        assertFalse(Files.exists(source.resolve("out")));
        assertEquals(INPUT_UNREADABLE, assertThrows(JobException.class,
                () -> new LocalStore(root.resolve("missing"), workspace)).result().code());
        assertEquals(INPUT_UNREADABLE, assertThrows(JobException.class,
                () -> LocalStore.readManifest(source.resolve("data.parquet"))).result().code());
        assertEquals(INVALID_REQUEST, assertThrows(JobException.class,
                () -> store.publish("../input data", REQUIRED, stage -> fail())).result().code());
    }

    @Test
    void rejectsSymlinkRedirects() throws IOException {
        Files.createSymbolicLink(workspace.resolve(".cache"), source);
        Files.createSymbolicLink(source.resolve("link"), workspace);
        assertThrows(JobException.class, store::cache);
        assertThrows(JobException.class, () -> new LocalStore(source, workspace.resolve(".cache/out")));
        assertThrows(JobException.class, () -> store.resolve(new FileRef("link/file", "v")));
        assertFalse(Files.exists(source.resolve("out")));
        assertEquals(OUTPUT_INVALID, assertThrows(JobException.class, () ->
                store.publish("job", REQUIRED, stage ->
                        Files.createSymbolicLink(stage.resolve("report.json"), source.resolve("data.parquet"))))
                .result().code());
    }

    @Test
    void interruptionAndIncompleteResultsLeaveNoPartialOutput() throws IOException {
        var error = assertThrows(JobException.class, () -> store.publish("job", REQUIRED, stage -> {
            Files.writeString(stage.resolve("report.json"), "partial");
            assertFalse(Files.exists(workspace.resolve("job")));
            throw new IOException("模拟中断");
        }));
        assertEquals(OUTPUT_IO, error.result().code());
        for (var file : List.of("other", "report.json")) {
            assertEquals(OUTPUT_INVALID, assertThrows(JobException.class, () ->
                    store.publish("job", REQUIRED, stage -> Files.createFile(stage.resolve(file)))).result().code());
        }
        assertEquals("original", Files.readString(source.resolve("data.parquet")));
        try (var files = Files.list(workspace)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void neverReplacesExistingTarget() throws IOException {
        Path output = store.publish("job", REQUIRED, stage -> Files.writeString(stage.resolve("report.json"), "old"));
        assertEquals(OUTPUT_CONFLICT, assertThrows(JobException.class, () ->
                store.publish("job", REQUIRED, stage -> fail())).result().code());
        assertEquals("old", Files.readString(output.resolve("report.json")));
        assertEquals(OUTPUT_CONFLICT, assertThrows(JobException.class, () ->
                store.publish("late", REQUIRED, stage -> {
                    Files.writeString(stage.resolve("report.json"), "new");
                    Files.createDirectory(workspace.resolve("late"));
                })).result().code());
        assertFalse(Files.exists(workspace.resolve("late/report.json")));
    }

    @Test
    void concurrentRunsUseIndependentStagingDirectories() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = List.of("a", "b").stream().map(value -> executor.submit(() -> {
                try {
                    store.publish("job", REQUIRED, stage -> {
                        Files.writeString(stage.resolve("report.json"), value);
                        try {
                            barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new IOException(e);
                        }
                        assertEquals(value, Files.readString(stage.resolve("report.json")));
                    });
                    return value;
                } catch (JobException e) {
                    assertEquals(OUTPUT_CONFLICT, e.result().code());
                    return "";
                }
            })).toList();
        }
    }
}
