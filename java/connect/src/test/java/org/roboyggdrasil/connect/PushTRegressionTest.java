package org.roboyggdrasil.connect;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.roboyggdrasil.core.Job;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.roboyggdrasil.connect.LeRobotMetadata.JSON;

class PushTRegressionTest {
    @TempDir Path root;

    private LeRobotDataset load(Path input, String revision) throws Exception {
        var request = new Job.Import(1, input.toString(), root.resolve("runs/" + revision + "/manifest.json").toString());
        var result = LeRobotImporter.run(request, "lerobot/pusht", revision);
        return LeRobotDataset.open(Path.of(result.manifest()));
    }

    @Test
    @EnabledIfSystemProperty(named = "pusht.source", matches = ".+")
    void pinnedRevisionMatchesIndependentReference() throws Exception {
        Path source = Path.of(System.getProperty("pusht.source"));
        var fixture = Path.of("../../fixtures/pusht");
        var lock = JSON.readTree(Files.readString(fixture.resolve("source.json")));
        var expected = JSON.readTree(Files.readString(fixture.resolve("reference.json")));
        assertEquals(lock.get("revision"), expected.get("revision"));
        var dataset = load(source, expected.get("revision").asText());
        var summary = dataset.summary();
        assertEquals(List.of(), summary.problems());
        assertEquals(expected.path("episodes").longValue(), summary.actualEpisodes());
        assertEquals(expected.path("frames").longValue(), summary.actualFrames());
        var counts = summary.shards().get(expected.get("file").asText()).episodeRows();
        var controls = new ArrayList<List<LeRobotDataset.Frame>>();
        long physicalRow = 0;
        for (int id = 0; id < summary.actualEpisodes(); id++) {
            long count = expected.get("rowsByEpisodeIndex").get(id).longValue();
            assertEquals(count, counts.get((long) id), "轨迹 " + id);
            var episode = dataset.episodes().get((long) id);
            assertEquals(count, episode.declaredLength());
            var frames = dataset.frames(id);
            assertEquals(count, frames.size());
            if (id < 2) {
                controls.add(frames);
            }
            for (var frame : frames) {
                assertEquals(physicalRow, frame.ref().row());
                assertEquals(physicalRow - episode.startRow(), frame.ref().frameIndex());
                assertEquals(2, frame.action().size());
                assertEquals(2, frame.state().size());
                physicalRow++;
            }
        }
        assertEquals(summary.actualFrames(), physicalRow);
        for (var edge : expected.get("edges")) {
            long id = edge.get("episode").longValue();
            var ep = dataset.episodes().get(id);
            var frames = controls.get(Math.toIntExact(id));
            var ref = (edge.get("frameIndex").longValue() == 0 ? frames.getFirst() : frames.getLast()).ref();
            assertEquals(edge.get("row").longValue(), ref.row());
            assertEquals(edge.get("frameIndex").longValue(), ref.frameIndex());
            assertEquals(edge.get("timestampSeconds").doubleValue(), ref.timestampSeconds());
            var clip = ep.cameras().get("observation.image");
            long time = clip.locate(ref.timestampSeconds(), frames.getFirst().ref().timestampSeconds(), true).orElseThrow();
            assertTrue(clip.media().orElseThrow().contains(time));
            assertTrue(Math.abs(time - edge.get("videoUs").longValue()) <= 100_000);
        }
        for (var entry : lock.get("sha256").properties()) {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source.resolve(entry.getKey())));
            assertEquals(entry.getValue().asText(), HexFormat.of().formatHex(digest), entry.getKey());
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "pusht.samples", matches = ".+")
    void generatedSamplesKeepEvidence() throws Exception {
        var samples = Path.of(System.getProperty("pusht.samples"));
        var clean = load(samples.resolve("clean"), "clean");
        assertTrue(clean.summary().problems().isEmpty());
        var gap = load(samples.resolve("gap"), "gap");
        assertEquals(3, gap.frames(0).get(2).ref().frameIndex());
        assertEquals(clean.episodes().get(1L).startRow() - 1, gap.frames(1).getFirst().ref().row());
        var duplicate = load(samples.resolve("duplicate-time"), "duplicate").frames(0);
        assertEquals(duplicate.get(1).ref().timestampSeconds(), duplicate.get(2).ref().timestampSeconds());
        assertTrue(load(samples.resolve("nan-action"), "nan").frames(1).get(2).action().get(1).isNaN());
        var missing = load(samples.resolve("missing-media"), "missing");
        assertEquals(clean.frames(0).size(), missing.frames(0).size());
        assertTrue(missing.summary().problems().stream().anyMatch(p -> p.path().endsWith(".mp4")));
    }
}
