package org.roboyggdrasil.connect;

import org.roboyggdrasil.core.*;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.roboyggdrasil.core.Job.ErrorCode.*;

public final class LeRobotImporter {
    private LeRobotImporter() {}

    /** 输出清单所在目录是一次导入的完整结果，必须尚不存在。修订由调用方指定。 */
    public static Job.Imported run(Job.Import request, String source, String revision) throws JobException {
        Path output = Path.of(request.outputManifest()).toAbsolutePath().normalize();
        Path directory = output.getParent();
        if (directory == null || directory.getParent() == null || source == null || source.isBlank()
                || revision == null || revision.isBlank()) {
            throw new JobException(INVALID_REQUEST, "需要数据源、修订和独立的导入目录", null);
        }
        String name = output.getFileName().toString();
        if (name.equalsIgnoreCase("index.json") || name.equalsIgnoreCase("summary.json")) {
            throw new JobException(INVALID_REQUEST, "清单文件名与索引或核对结果冲突", null);
        }
        var store = new LocalStore(Path.of(request.sourceDirectory()), directory.getParent());
        var dataset = inspect(store, source, revision);
        var result = store.publish(directory.getFileName().toString(), List.of(name, "index.json", "summary.json"),
                stage -> {
                    Files.writeString(stage.resolve(name), JsonCodec.write(dataset.manifest()));
                    Files.writeString(stage.resolve("index.json"), JsonCodec.write(dataset.episodes().values()));
                    Files.writeString(stage.resolve("summary.json"), JsonCodec.write(dataset.summary()));
                    LeRobotDataset.open(stage.resolve(name));
                });
        return new Job.Imported(Job.VERSION, result.resolve(name).toString());
    }

    private static LeRobotDataset inspect(LocalStore store, String source, String revision) throws JobException {
        try (var parquet = new Parquet()) {
            var meta = new LeRobotMetadata(store, source, revision, parquet);
            var index = meta.index();
            var summary = new Reconciliation(meta.problems).check(parquet, store, index,
                    meta.count("total_episodes"), meta.count("total_frames"));
            return new LeRobotDataset(meta.manifest(), index, summary);
        } catch (JobException e) {
            throw e;
        } catch (IOException | SQLException | IllegalArgumentException e) {
            throw new JobException(INPUT_UNREADABLE, "无法导入 LeRobot 数据，" + e.getMessage(), e);
        }
    }
}
