package org.roboyggdrasil.connect;

import org.roboyggdrasil.core.*;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.*;

import static org.roboyggdrasil.core.Job.ErrorCode.*;

/** 持久化的索引和核对结果。打开后按需读取源分片，不缓存帧数据。 */
public final class LeRobotDataset {
    public record Feature(String dtype, List<Integer> shape) {
        public Feature {
            shape = List.copyOf(shape);
        }
    }

    public record Frame(FrameRef ref, List<Double> state, List<Double> action, Map<String, Feature> features) {}

    /** 元数据时间单位为秒。只有片段边界可用时才能构造 Core 媒体引用。 */
    public record Clip(EpisodeId episode, String camera, FileRef file, Double startSeconds, Double endSeconds,
                       Long startUs, Long endUs) {
        public Clip(EpisodeId episode, String camera, FileRef file, Double startSeconds, Double endSeconds) {
            this(episode, camera, file, startSeconds, endSeconds, micros(startSeconds), micros(endSeconds));
        }

        public Clip {
            if (!Objects.equals(startUs, micros(startSeconds)) || !Objects.equals(endUs, micros(endSeconds))) {
                throw new IllegalArgumentException("片段微秒边界与源时间不一致");
            }
        }

        public Optional<MediaRef> media() {
            return startUs != null && endUs != null && startUs < endUs
                    ? Optional.of(new MediaRef(episode, camera, file, startUs, endUs)) : Optional.empty();
        }

        private static Long micros(Double seconds) {
            return seconds != null && seconds >= 0 && seconds * 1_000_000 < Long.MAX_VALUE
                    ? Math.round(seconds * 1_000_000) : null;
        }

        public OptionalLong locate(double timestampSeconds, double originSeconds, boolean sameRate) {
            Long offset = micros(timestampSeconds - originSeconds);
            if (!sameRate || offset == null || startUs == null || endUs == null || offset >= endUs - startUs) {
                return OptionalLong.empty();
            }
            return OptionalLong.of(startUs + offset);
        }
    }

    public record Episode(EpisodeId id, FileRef metadata, List<String> tasks, List<Long> taskIndices, FileRef data,
                          long globalStart, long globalEnd, long declaredLength,
                          long startRow, long endRow, Map<String, Clip> cameras) {
        public Episode {
            tasks = List.copyOf(tasks);
            taskIndices = List.copyOf(taskIndices);
            cameras = Map.copyOf(cameras);
            if (globalStart < 0 || globalEnd <= globalStart || startRow < 0 || endRow <= startRow
                    || globalEnd - globalStart != endRow - startRow) {
                throw new IllegalArgumentException("轨迹行区间无效 " + id.episodeIndex());
            }
        }
    }

    public record Problem(String path, Long episode, String reason, boolean blocksFrames) {}

    public record Shard(long globalStart, long rows, Map<Long, Long> episodeRows) {
        public Shard {
            episodeRows = Map.copyOf(episodeRows);
        }
    }

    public record Summary(long declaredEpisodes, long actualEpisodes, long declaredFrames, long actualFrames,
                          Map<String, Shard> shards, List<Problem> problems) {
        public Summary {
            shards = Map.copyOf(shards);
            problems = List.copyOf(problems);
        }
    }

    private final SourceManifest manifest;
    private final Map<Long, Episode> episodes;
    private final Map<String, Feature> features;
    private final Summary summary;

    LeRobotDataset(SourceManifest manifest, List<Episode> index, Summary summary) {
        this.manifest = manifest;
        this.summary = Objects.requireNonNull(summary);
        var metadata = manifest.metadata();
        features = LeRobotMetadata.features(metadata.path("info"));
        var files = Set.copyOf(manifest.files());
        var byId = new LinkedHashMap<Long, Episode>();
        for (var episode : index) {
            var id = episode.id();
            if (!id.source().equals(metadata.path("source").asText())
                    || !id.revision().equals(metadata.path("revision").asText())
                    || !files.contains(episode.data()) || !files.contains(episode.metadata())
                    || byId.put(id.episodeIndex(), episode) != null) {
                throw new IllegalArgumentException("索引与清单不一致 " + id);
            }
            episode.cameras().forEach((key, clip) -> {
                if (!key.equals(clip.camera()) || !id.equals(clip.episode()) || !files.contains(clip.file())) {
                    throw new IllegalArgumentException("相机引用与轨迹或清单不一致 " + key);
                }
            });
        }
        if (byId.isEmpty()) {
            throw new IllegalArgumentException("清单缺少轨迹");
        }
        episodes = Collections.unmodifiableMap(byId);
    }

    public static LeRobotDataset open(Path manifestPath) throws JobException {
        var manifest = LocalStore.readManifest(manifestPath);
        if (!"v3.0".equals(manifest.metadata().path("info").path("codebase_version").asText())) {
            throw new JobException(UNSUPPORTED_FORMAT, "需要 LeRobot v3.0 来源清单", null);
        }
        try {
            var index = LeRobotMetadata.JSON.readValue(
                    Files.readString(manifestPath.resolveSibling("index.json")), Episode[].class);
            var summary = LeRobotMetadata.JSON.readValue(
                    Files.readString(manifestPath.resolveSibling("summary.json")), Summary.class);
            return new LeRobotDataset(manifest, List.of(index), summary);
        } catch (IOException | IllegalArgumentException | NullPointerException e) {
            throw new JobException(INPUT_UNREADABLE, "无法读取轨迹索引或核对结果", e);
        }
    }

    public SourceManifest manifest() { return manifest; }
    public Map<Long, Episode> episodes() { return episodes; }
    public Map<String, Feature> features() { return features; }
    public Summary summary() { return summary; }

    Episode readable(long episodeIndex) throws JobException {
        var episode = episodes.get(episodeIndex);
        if (episode == null) {
            throw new JobException(INVALID_REQUEST, "轨迹不在索引中 " + episodeIndex, null);
        }
        for (var issue : summary.problems()) {
            if (issue.blocksFrames() && (Objects.equals(issue.episode(), episodeIndex)
                    || (issue.episode() == null && issue.path().equals(episode.data().path())))) {
                throw new JobException(INPUT_UNREADABLE, issue.path() + " 轨迹 " + episodeIndex + " " + issue.reason(), null);
            }
        }
        return episode;
    }

    public List<Frame> frames(long episodeIndex) throws JobException {
        var episode = readable(episodeIndex);
        var path = LocalStore.resolve(Path.of(manifest.sourceRoot()), episode.data());
        try (var parquet = new Parquet()) {
            return parquet.frames(path, episode, features);
        } catch (SQLException | IOException e) {
            throw new JobException(INPUT_UNREADABLE,
                    "无法读取 " + episode.data().path() + " 的轨迹 " + episodeIndex + "，请核对行区间与列", e);
        }
    }
}
