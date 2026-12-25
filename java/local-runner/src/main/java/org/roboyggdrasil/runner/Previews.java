package org.roboyggdrasil.runner;

import org.roboyggdrasil.connect.LeRobotDataset;
import org.roboyggdrasil.core.JsonCodec;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 仅将索引中允许的片段交给浏览器，预览零点对应原片段起点。 */
final class Previews {
    static final class Failure extends IOException {
        Failure(String reason) { super(reason); }
    }

    private final LocalStore store;
    private final Map<LeRobotDataset.Clip, Path> files = new HashMap<>();

    Previews(LeRobotDataset dataset, Path report) throws IOException {
        store = new LocalStore(Path.of(dataset.manifest().sourceRoot()), report.toAbsolutePath().getParent());
    }

    synchronized Path get(LeRobotDataset.Clip clip) throws IOException {
        if (files.containsKey(clip)) return files.get(clip);
        Path source = store.resolve(clip.file());
        if (!Files.isRegularFile(source)) throw new Failure("源视频缺失，仍可复核数值和证据");
        var directory = Files.createTempDirectory(store.cache(), "preview-");
        var target = directory.resolve("clip.mp4");
        long duration = clip.endUs() - clip.startUs();
        var process = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-protocol_whitelist", "file",
                "-f", "mov", "-ss", clip.startUs() + "us", "-i", source.toString(), "-t", duration + "us",
                "-map", "0:v:0", "-an", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                target.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!process.waitFor(90, TimeUnit.SECONDS)) throw new Failure("生成预览超时");
            if (process.exitValue() != 0 || !Files.isRegularFile(target) || Files.size(target) < 512) {
                throw new Failure("视频解码或 H.264 预览编码失败");
            }
            Files.writeString(directory.resolve("mapping.json"), JsonCodec.write(Map.of(
                    "source", clip, "previewStartUs", 0, "previewEndUs", duration, "rate", 1)));
            files.put(clip, target);
            return target;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("预览已中断");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
