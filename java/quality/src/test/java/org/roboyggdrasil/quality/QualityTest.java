package org.roboyggdrasil.quality;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.roboyggdrasil.connect.LeRobotImporter;
import org.roboyggdrasil.core.Job;
import org.roboyggdrasil.core.JobException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.roboyggdrasil.quality.Report.*;

class QualityTest {
    @TempDir Path root;
    Path source, manifest;
    int count;
    MediaProbe media = path -> new MediaProbe.Video(600000L,
            new TreeSet<>(List.of(0L,100000L,200000L,300000L,400000L,500000L)), null);

    void table(String file, String sql) throws Exception {
        try (var db = DriverManager.getConnection("jdbc:duckdb:");
             var query = db.prepareStatement("COPY (" + sql + ") TO ? (FORMAT PARQUET)")) {
            query.setString(1, source.resolve(file).toString());
            query.execute();
        }
    }

    void data(String frames, String times, String vectors) throws Exception {
        table("rows.parquet", """
                SELECT (i//3)::BIGINT AS episode_index, (%s)::BIGINT AS frame_index,
                       (%s)::DOUBLE AS "timestamp", %s
                FROM range(6) t(i)
                """.formatted(frames, times, vectors));
    }

    static final String VECTORS = "[0,1]::FLOAT[] AS \"observation.state\", [0,1]::FLOAT[] AS action";

    @BeforeEach
    void setup() throws Exception {
        source = root.resolve("input");
        Files.createDirectories(source.resolve("meta/episodes"));
        Files.writeString(source.resolve("meta/info.json"), """
                {"codebase_version":"v3.0","fps":10,"total_episodes":2,"total_frames":6,
                 "data_path":"rows.parquet","video_path":"{video_key}.mp4","features":{
                 "episode_index":{"dtype":"int64","shape":[1]},"frame_index":{"dtype":"int64","shape":[1]},
                 "timestamp":{"dtype":"float64","shape":[1]},"cam":{"dtype":"video","shape":[96,96,3]},
                 "observation.state":{"dtype":"float32","shape":[2]},
                 "action":{"dtype":"float32","shape":[2],"min":[0,0],"max":[2,2]}}}
                """);
        Files.writeString(source.resolve("cam.mp4"), "probe fixture");
        table("meta/tasks.parquet", "SELECT 0 task_index, 'push' __index_level_0__");
        table("meta/episodes/eps.parquet", """
                SELECT i AS episode_index, 3*i AS dataset_from_index, 3*i+3 AS dataset_to_index, 3 AS length,
                       0 AS "data/chunk_index", 0 AS "data/file_index", ['push'] AS tasks,
                       0 AS "videos/cam/chunk_index", 0 AS "videos/cam/file_index",
                       i*0.3 AS "videos/cam/from_timestamp", (i+1)*0.3 AS "videos/cam/to_timestamp"
                FROM range(2) t(i)
                """);
        data("i%3", "(i%3)/10.0", VECTORS);
        manifest = root.resolve("runs/import/manifest.json");
        LeRobotImporter.run(new Job.Import(1, source.toString(), manifest.toString()), "test", "v1");
    }

    Report check(String options, long stop) throws Exception {
        var request = new Job.Check(1, manifest.toString(), 0, stop, "v1",
                (ObjectNode) JSON.readTree(options), root.resolve("runs/check" + count++).toString());
        return Report.open(Path.of(Quality.run(request, media).reportDirectory()));
    }

    private List<String> types(Report report) {
        return report.findings().stream().map(Finding::type).toList();
    }

    @Test
    void cleanSubsetAndIntegrity() throws Exception {
        var result = check("{}", 1);
        assertEquals(5, result.coverage().size());
        assertEquals(3, result.summary().frames());
        assertEquals(1, result.summary().passed());
        assertEquals(1.0, result.summary().passRate());
        assertTrue(result.findings().isEmpty());
        assertEquals(200000L, result.coverage().getLast().probes().getLast().actualUs());
        var report = root.resolve("runs/check0");
        Files.writeString(report.resolve("findings.jsonl"), "partial");
        assertThrows(JobException.class, () -> Report.open(report));
        Files.delete(report.resolve("complete.json"));
        assertThrows(JobException.class, () -> Report.open(report));
    }

    @Test
    void frameNumberEvidenceAndDirection() throws Exception {
        data("CASE WHEN i=1 THEN 2 WHEN i=2 THEN 2 ELSE i%3 END", "(i%3)/10.0", VECTORS);
        var result = check("{}", 2);
        assertEquals(List.of("gap","duplicate"), types(result));
        assertEquals(0, result.findings().getFirst().previousRow());
        assertEquals(2, result.findings().getFirst().frame());
        assertEquals(0.5, result.summary().passRate());
        data("CASE WHEN i=2 THEN 0 ELSE i%3 END", "(i%3)/10.0", VECTORS);
        assertEquals(List.of("reverse"), types(check("{}", 2)));
    }

    @Test
    void timeInvalidNeighborAndBoundary() throws Exception {
        String only = "{\"rules\":[\"Q03\"]}";
        data("i%3", "CASE WHEN i=1 THEN 'NaN'::DOUBLE ELSE i/10 END", VECTORS);
        assertEquals(List.of("non_finite"), types(check(only, 1)));
        data("i%3", "CASE WHEN i=2 THEN 0 ELSE 0.1 END", VECTORS);
        assertEquals(List.of("duplicate","interval","reverse","interval"), types(check(only, 1)));
        data("i%3", "i*0.101", VECTORS);
        assertTrue(check(only, 1).findings().isEmpty());
        data("i%3", "i*0.102", VECTORS);
        assertEquals(List.of("interval","interval"), types(check(only, 1)));
    }

    @Test
    void nonFiniteValuesAreStringsAndLimitsAreExplicit() throws Exception {
        data("i%3", "i/10", "['-Infinity','Infinity']::FLOAT[] AS \"observation.state\", ['NaN'::FLOAT,5]::FLOAT[] AS action");
        var result = check("{\"rules\":[\"Q04\"]}", 1);
        assertEquals(List.of("-Infinity","Infinity","NaN","5.0"),
                result.findings().stream().filter(f -> f.row()==0).map(Finding::actual).toList());
        assertEquals(1, result.findings().getLast().dimension());
        assertEquals("range", result.findings().getLast().type());
    }

    @Test
    void shapeDoesNotHideStateOrOtherChecks() throws Exception {
        data("i%3", "(i%3)/10", "['NaN'::FLOAT,0]::FLOAT[] AS \"observation.state\", [0]::FLOAT[] AS action");
        var result = check("{}", 1);
        assertTrue(types(result).containsAll(List.of("shape","non_finite")));
        assertEquals(List.of(Status.ISSUES, Status.PASS, Status.PASS, Status.INCOMPLETE, Status.PASS),
                result.coverage().stream().map(Coverage::status).toList());
        data("i%3", "i/10", "[1,2]::DOUBLE[] AS action");
        assertTrue(types(check("{}", 1)).containsAll(List.of("dtype","missing_column")));
    }

    @Test
    void missingVideoAndUnavailableDecoder() throws Exception {
        media = path -> new MediaProbe.Video(null, new TreeSet<>(), "解码器不可用");
        var result = check("{}", 1);
        assertEquals(Status.INCOMPLETE, result.coverage().getLast().status());
        assertNull(result.summary().passRate());
        assertEquals(0.0, result.summary().coverageRate());
        Files.delete(source.resolve("cam.mp4"));
        result = check("{}", 1);
        assertEquals(List.of("missing_file"), types(result));
        assertEquals(Status.PASS, result.coverage().get(3).status());
        assertEquals(Status.INCOMPLETE, result.coverage().getLast().status());
    }

    @Test
    void truncatedVideoAndLastFrameDuration() throws Exception {
        media = path -> new MediaProbe.Video(250000L, new TreeSet<>(List.of(0L,200000L)), null);
        data("i%3", "i*0.11", VECTORS);
        var result = check("{\"rules\":[\"Q05\"]}", 1);
        assertEquals(List.of("sample_coverage","truncated"), types(result));
        assertEquals(Status.ISSUES, result.coverage().getFirst().status());
    }

    @Test
    void zeroDenominators() {
        var s = summarize(0, List.of(new Coverage(0, "Q05", Status.NOT_APPLICABLE, "无相机", List.of())), List.of());
        assertNull(s.passRate());
        assertNull(s.coverageRate());
    }

    @Test
    void repeatThresholdAndChangedCoverage() throws Exception {
        data("i*2", "i*0.2", VECTORS);
        var strict = check("{}", 1);
        var again = Comparison.compare(strict, check("{}", 1));
        assertTrue(again.added().isEmpty() && again.resolved().isEmpty() && again.coverageChanges().isEmpty());
        var relaxed = check("{\"Q03\":{\"toleranceUs\":120000}}", 1);
        var forward = Comparison.compare(strict, relaxed);
        var backward = Comparison.compare(relaxed, strict);
        assertEquals(2, forward.resolved().size());
        assertEquals(forward.resolved(), backward.added());
        assertEquals(forward.persistent(), backward.persistent());
        assertEquals(1, forward.configurationChanges().size());
        var partial = Comparison.compare(strict, check("{\"rules\":[\"Q02\"]}", 1));
        assertTrue(partial.resolved().isEmpty());
        assertFalse(partial.incomparable().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings={"{\"rules\":[\"Q09\"]}", "{\"Q03\":{\"toleranceUs\":-1}}", "{\"rules\":[]}", "{\"Q03\":{\"toleranceUs\":1.5}}"})
    void invalidConfiguration(String options) {
        assertThrows(JobException.class, () -> check(options, 1));
    }

    @Test
    void rejectsUnknownVersionAndRange() {
        assertThrows(JobException.class, () -> check("{}", 3));
        assertThrows(JobException.class, () -> Rules.select(new Job.Check(1, "m", 0, 1, "v99", JSON.createObjectNode(), "r")));
    }
}
