package org.roboyggdrasil.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReferenceTest {
    @Test
    void episodeIdentityIncludesSourceAndRevision() {
        var id = new EpisodeId("pusht", "a", 1);
        assertNotEquals(id, new EpisodeId("pusht", "b", 1));
        assertNotEquals(id, new EpisodeId("other", "a", 1));
    }

    @Test
    void sharedPushTFilesPreservePhysicalRowsAndHalfOpenSegments() {
        String revision = "7628202a2180972f291ba1bc6723834921e72c19";
        var first = new EpisodeId("lerobot/pusht", revision, 0);
        var second = new EpisodeId("lerobot/pusht", revision, 1);
        var data = new FileRef("data/chunk-000/file-000.parquet", revision);
        var video = new FileRef("videos/observation.image/chunk-000/file-000.mp4", revision);
        var rows = List.of(new FrameRef(first, data, 160, 160, 16), new FrameRef(second, data, 161, 0, 0));
        var segments = Map.of(
                first, new MediaRef(first, "observation.image", video, 0, 16_100_000),
                second, new MediaRef(second, "observation.image", video, 16_100_000, 27_900_000));
        assertEquals(160, rows.getFirst().row());
        assertEquals(161, rows.get(1).row());
        assertTrue(segments.get(rows.getFirst().episode()).contains(16_000_000));
        assertFalse(segments.get(rows.get(0).episode()).contains(16_100_000));
        var segment = segments.get(rows.get(1).episode());
        assertTrue(segment.contains(16_100_000));
        assertFalse(segment.contains(27_900_000));
        assertThrows(IllegalArgumentException.class, () -> new MediaRef(first, "camera", video, 5, 5));
        assertThrows(IllegalArgumentException.class, () -> new FrameRef(first, data, -1, 0, 0));
    }

    @Test
    void repeatedFrameAndTimestampDoNotCollapsePhysicalRows() {
        var id = new EpisodeId("synthetic", "v1", 1);
        var file = new FileRef("rows.parquet", "v1");
        var rows = List.of(new FrameRef(id, file, 5, 0, 0), new FrameRef(id, file, 6, 0, 0));
        assertEquals(2, Set.copyOf(rows).size());
    }
}
