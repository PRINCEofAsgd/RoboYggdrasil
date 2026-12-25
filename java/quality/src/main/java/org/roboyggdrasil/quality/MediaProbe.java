package org.roboyggdrasil.quality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

@FunctionalInterface
public interface MediaProbe {
    record Video(Long durationUs, NavigableSet<Long> timestamps, String failure) {
        Long nearest(long target, long start, long end) {
            var range = timestamps.subSet(start, true, end, false);
            Long left = range.floor(target), right = range.ceiling(target);
            if (left == null) return right;
            if (right == null) return left;
            return target - left <= right - target ? left : right;
        }
    }

    Video inspect(Path path);

    default String environment() { return "自定义探测器"; }

    /** 同一修订的共享视频只解码一次。检查只使用各片段的两个探测点。 */
    static MediaProbe ffprobe() {
        return new MediaProbe() {
            private final Map<Path, Video> cache = new HashMap<>();
            private String version = "未探测或不可用";

            public Video inspect(Path path) {
                return cache.computeIfAbsent(path, file -> decode(file, v -> version = v));
            }

            public String environment() { return "ffprobe " + version; }
        };
    }

    private static Video decode(Path path, java.util.function.Consumer<String> version) {
        var points = new TreeSet<Long>();
        Path output = null;
        Process process = null;
        try {
            output = Files.createTempFile("roboyggdrasil-probe-", ".json");
            process = new ProcessBuilder("ffprobe", "-v", "error", "-protocol_whitelist", "file",
                    "-f", "mov", "-select_streams", "v:0", "-show_entries",
                    "program_version=version:stream=duration:frame=best_effort_timestamp_time", "-of", "json", path.toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(output.toFile()).start();
            if (!process.waitFor(120, TimeUnit.SECONDS)) return new Video(null, points, "视频探测超时");
            var result = Report.JSON.readTree(output.toFile());
            version.accept(result.at("/program_version/version").asText("未知版本"));
            double seconds = result.at("/streams/0/duration").asDouble(Double.NaN);
            Long duration = Double.isFinite(seconds) ? Math.round(seconds * 1_000_000) : null;
            for (var frame : result.path("frames")) {
                double time = frame.path("best_effort_timestamp_time").asDouble(Double.NaN);
                if (Double.isFinite(time)) points.add(Math.round(time * 1_000_000));
            }
            return new Video(duration, points, process.exitValue() == 0 && !points.isEmpty()
                    ? null : "解码失败或没有可读画面");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Video(null, points, "视频探测中断");
        } catch (IOException e) {
            return new Video(null, points, "ffprobe 不可用或无法读取视频");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (output != null) {
                try { Files.deleteIfExists(output); }
                catch (IOException ignored) { output.toFile().deleteOnExit(); }
            }
        }
    }
}
