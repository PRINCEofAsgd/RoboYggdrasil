package org.roboyggdrasil.connect;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.roboyggdrasil.core.*;
import org.roboyggdrasil.store.local.LocalStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.roboyggdrasil.core.Job.ErrorCode.*;

class LeRobotImporterTest {
    private static final String INFO = """
            {"codebase_version":"v3.0","fps":10,"total_frames":9,"total_episodes":3,
             "data_path":"sample/{chunk_index:03d}/rows-{file_index:03d}.parquet",
             "video_path":"video/{video_key}/{chunk_index:03d}-{file_index:03d}.mp4",
             "features":{"observation.state":{"dtype":"float32","shape":[2]},
                         "action":{"dtype":"float32","shape":[2]},
                         "cam":{"dtype":"video","shape":[96,96,3]},
                         "side":{"dtype":"video","shape":[96,96,3]}}}
            """;
    private static final String META = """
            SELECT id episode_index, start_at dataset_from_index, stop_at dataset_to_index,
                   stop_at-start_at AS length, ['Push'] tasks,
                   1 AS "data/chunk_index", shard AS "data/file_index",
                   0 AS "videos/cam/chunk_index", 3 AS "videos/cam/file_index",
                   start_at/10.0 AS "videos/cam/from_timestamp", stop_at/10.0 AS "videos/cam/to_timestamp",
                   2 AS "videos/side/chunk_index", 8 AS "videos/side/file_index",
                   12.0 AS "videos/side/from_timestamp", 17.0 AS "videos/side/to_timestamp"
            FROM (VALUES (0, 0, 2, 0), (1, 2, 7, 1), (2, 7, 9, 1)) AS t(id, start_at, stop_at, shard)
            """;
    private static final String VALUES = """
            SELECT id episode_index, f frame_index, t AS "timestamp", [1.25, 2.5]::FLOAT[] AS "observation.state",
                   [3, a]::DOUBLE[] AS action
            FROM (VALUES (1,0,0.0,1), (1,2,0.1,'NaN'::DOUBLE), (1,2,0.1,3),
                         (1,1,0.3,'Infinity'::DOUBLE), (1,4,0.4,5), (2,0,0.0,6), (2,1,0.1,7)) AS v(id,f,t,a)
            """;
    private static final String SHARD = "sample/001/rows-001.parquet";
    private static final String EPISODES = "meta/episodes/chunk-000/file-000.parquet";

    @TempDir Path root;
    private Path source;
    private Path output;

    private void parquet(String relative, String select) throws Exception {
        Path path = source.resolve(relative);
        Files.createDirectories(path.getParent());
        try (var db = DriverManager.getConnection("jdbc:duckdb:");
             var query = db.prepareStatement("COPY (" + select + ") TO ? (FORMAT PARQUET)")) {
            query.setString(1, path.toString());
            query.execute();
        }
    }

    @BeforeEach
    void fixture() throws Exception {
        source = Files.createDirectory(root.resolve("Push T's files"));
        output = root.resolve("runs/result/source.json");
        Files.createDirectories(source.resolve("meta"));
        Files.writeString(source.resolve("meta/info.json"), INFO);
        parquet("meta/tasks.parquet", "SELECT 0 task_index, 'Push' __index_level_0__");
        parquet(EPISODES, META);
        parquet("sample/001/rows-000.parquet", """
                SELECT 0 episode_index, i frame_index, i/10.0 AS "timestamp",
                       [1,2] AS "observation.state", [3,4] AS "action" FROM range(2) t(i)
                """);
        parquet(SHARD, VALUES);
        Files.writeString(Files.createDirectories(source.resolve("video/cam")).resolve("000-003.mp4"), "media");
    }

    private LeRobotDataset load() throws Exception {
        var request = new Job.Import(1, source.toString(), output.toString());
        var imported = LeRobotImporter.run(request, "synthetic", "revision");
        return LeRobotDataset.open(Path.of(imported.manifest()));
    }

    @Test
    void sharedShardPreservesOrderFeaturesAndEvidence() throws Exception {
        var dataset = load();
        var manifest = LocalStore.readManifest(output);
        assertEquals(dataset.manifest(), manifest);
        assertEquals("Push", manifest.metadata().at("/tasks/0").asText());
        assertEquals(10, manifest.metadata().at("/info/fps").intValue());
        assertEquals(9, dataset.summary().actualFrames());
        assertEquals(2, dataset.summary().shards().get(SHARD).globalStart());
        var ep = dataset.episodes().get(1L);
        assertEquals(List.of("Push"), ep.tasks());
        assertEquals(List.of(0L), ep.taskIndices());
        assertEquals(0, ep.startRow());
        assertEquals(5, ep.endRow());
        assertEquals(5, dataset.episodes().get(2L).startRow());
        assertEquals(7, dataset.episodes().get(2L).endRow());
        var rows = dataset.frames(1);
        assertEquals(List.of(0L,2L,2L,1L,4L), rows.stream().map(f -> f.ref().frameIndex()).toList());
        assertEquals(List.of(0L,1L,2L,3L,4L), rows.stream().map(f -> f.ref().row()).toList());
        assertEquals(rows.get(1).ref().timestampSeconds(), rows.get(2).ref().timestampSeconds());
        assertEquals(List.of(1.25, 2.5), rows.getFirst().state());
        assertTrue(rows.get(1).action().get(1).isNaN());
        assertEquals(Double.POSITIVE_INFINITY, rows.get(3).action().get(1));
        assertEquals(List.of(2), rows.getFirst().features().get("action").shape());
        assertEquals(new FrameRef(ep.id(), ep.data(), 0, 0, 0), rows.getFirst().ref());
        assertEquals(5, dataset.frames(2).getFirst().ref().row());
        assertEquals(INVALID_REQUEST, assertThrows(JobException.class, () -> dataset.frames(99)).result().code());
        assertEquals(OUTPUT_CONFLICT, assertThrows(JobException.class, this::load).result().code());
    }

    @Test
    void missingTaskNamesAreDiagnosedWithoutLosingRows() throws Exception {
        parquet(EPISODES, META.replace("['Push'] tasks", "NULL::VARCHAR[] tasks"));
        var dataset = load();
        assertTrue(dataset.episodes().get(1L).taskIndices().isEmpty());
        assertTrue(dataset.summary().problems().stream().anyMatch(p -> p.reason().contains("任务列表")));
        assertEquals(5, dataset.frames(1).size());
    }

    @Test
    void inconsistentMediaIndexIsRejectedOnReopen() throws Exception {
        load();
        Path index = output.resolveSibling("index.json");
        var json = LeRobotMetadata.JSON.readTree(Files.readString(index));
        var clip = (com.fasterxml.jackson.databind.node.ObjectNode) json.at("/1/cameras/cam");
        assertEquals(200_000, clip.get("startUs").longValue());
        clip.put("startUs", 1);
        Files.writeString(index, JsonCodec.write(json));
        assertEquals(INPUT_UNREADABLE, assertThrows(JobException.class, () -> LeRobotDataset.open(output)).result().code());
    }

    @Test
    void independentCamerasAndMissingMediaKeepExpectedReferences() throws Exception {
        var dataset = load();
        var cams = dataset.episodes().get(1L).cameras();
        var clip = cams.get("side");
        assertEquals("video/side/002-008.mp4", clip.file().path());
        assertTrue(dataset.manifest().files().contains(clip.file()));
        assertEquals(1, dataset.summary().problems().size());
        assertEquals(clip.file().path(), dataset.summary().problems().getFirst().path());
        assertEquals(12.0, clip.startSeconds());
        assertEquals(12_800_000, clip.locate(0.8, 0, true).orElseThrow());
        assertEquals(12_800_000, clip.locate(10.8, 10, true).orElseThrow());
        assertTrue(clip.locate(5, 0, true).isEmpty());
        assertTrue(clip.locate(-0.1, 0, true).isEmpty());
        assertTrue(clip.locate(Double.NaN, 0, true).isEmpty());
        assertTrue(clip.locate(0, 0, false).isEmpty());
        assertEquals(200_000, cams.get("cam").locate(0, 0, true).orElseThrow());
        assertTrue(cams.get("cam").locate(0.5, 0, true).isEmpty());
    }

    @Test
    void missingTimeDoesNotPreventTableReads() throws Exception {
        parquet(EPISODES, META.replace("17.0 AS", "NULL AS"));
        var dataset = load();
        var clip = dataset.episodes().get(0L).cameras().get("side");
        assertTrue(clip.media().isEmpty());
        assertTrue(clip.locate(0.1, 0, true).isEmpty());
        assertEquals(2, dataset.frames(0).size());
    }

    @Test
    void wrongOwnershipBlocksOnlyAffectedRange() throws Exception {
        parquet(SHARD, VALUES.replace("(1,4,0.4,5)", "(8,4,0.4,5)"));
        var dataset = load();
        var error = assertThrows(JobException.class, () -> dataset.frames(1));
        assertTrue(error.getMessage().contains("文件行 4"));
        assertEquals(2, dataset.frames(2).size());
        assertEquals(2, dataset.frames(0).size());
        assertTrue(dataset.summary().problems().stream().anyMatch(p ->
                p.path().equals(SHARD) && Long.valueOf(8).equals(p.episode())));
    }

    @Test
    void nullEpisodeColumnValueDoesNotBlockNeighbor() throws Exception {
        parquet(SHARD, VALUES.replace("(1,4,0.4,5)", "(NULL,4,0.4,5)"));
        var dataset = load();
        assertEquals(9, dataset.summary().actualFrames());
        assertTrue(assertThrows(JobException.class, () -> dataset.frames(1)).getMessage().contains("缺少轨迹编号"));
        assertEquals(2, dataset.frames(2).size());
    }

    @Test
    void truncatedShardIsReportedAndUnaffectedRowsRemainReadable() throws Exception {
        parquet(SHARD, VALUES + " LIMIT 6");
        var dataset = load();
        assertEquals(8, dataset.summary().actualFrames());
        assertEquals(5, dataset.frames(1).size());
        assertThrows(JobException.class, () -> dataset.frames(2));
        assertTrue(dataset.summary().problems().stream().anyMatch(p -> p.reason().contains("分片行数")));
    }

    @Test
    void missingShardAndTasksRemainInManifest() throws Exception {
        Files.delete(source.resolve(SHARD));
        Files.delete(source.resolve("meta/tasks.parquet"));
        var dataset = load();
        assertTrue(dataset.manifest().files().contains(new FileRef(SHARD, "revision")));
        assertTrue(dataset.manifest().files().contains(new FileRef("meta/tasks.parquet", "revision")));
        assertThrows(JobException.class, () -> dataset.frames(1));
        assertEquals(2, dataset.frames(0).size());
    }

    @Test
    void badFormatAndAmbiguousBoundaryDoNotPublish() throws Exception {
        Files.writeString(source.resolve("meta/info.json"), INFO.replace("v3.0", "v4.0"));
        var error = assertThrows(JobException.class, this::load);
        assertEquals(UNSUPPORTED_FORMAT, error.result().code());
        assertTrue(error.getMessage().contains("v4.0"));
        Files.writeString(source.resolve("meta/info.json"), INFO);
        parquet(EPISODES, META.replace("(1, 2, 7, 1)", "(1, 2, 2, 1)"));
        error = assertThrows(JobException.class, this::load);
        assertEquals(INPUT_UNREADABLE, error.result().code());
        assertTrue(error.getMessage().contains("轨迹 1"));
        assertFalse(Files.exists(output.getParent()));
    }

    @Test
    void changedSourceCannotLeakAdjacentRowsAfterImport() throws Exception {
        var dataset = load();
        parquet(SHARD, VALUES.replace("(1,4,0.4,5)", "(2,4,0.4,5)"));
        assertThrows(JobException.class, () -> dataset.frames(1));
    }
}
