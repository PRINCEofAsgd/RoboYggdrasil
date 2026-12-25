package org.roboyggdrasil.connect;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.roboyggdrasil.core.*;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.roboyggdrasil.connect.LeRobotDataset.*;
import static org.roboyggdrasil.core.Job.ErrorCode.*;

/** 先收集全部元数据，再按数据文件求基准。轨迹元数据的分片与数据分片不必相同。 */
final class LeRobotMetadata {
    static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES).build();

    private final LocalStore store;
    private final String source;
    private final String revision;
    private final Set<FileRef> files = new LinkedHashSet<>();
    private final Map<Long, String> tasks = new TreeMap<>();
    private final Map<String, Long> taskIds = new HashMap<>();
    private final Map<Long, Entry> entries = new TreeMap<>();
    private final Map<String, Feature> features;
    private final JsonNode info;
    final List<Problem> problems = new ArrayList<>();

    private record Entry(EpisodeId id, FileRef metadata, List<String> tasks, FileRef data,
                         long from, long to, long length, Map<String, Clip> cameras) {}

    LeRobotMetadata(LocalStore store, String source, String revision, Parquet parquet)
            throws IOException, SQLException {
        this.store = store;
        this.source = source;
        this.revision = revision;
        info = JSON.readTree(Files.readString(store.resolve(ref("meta/info.json"))));
        String version = info.path("codebase_version").asText("缺失");
        if (!"v3.0".equals(version)) {
            throw new JobException(UNSUPPORTED_FORMAT, "meta/info.json 不支持的 codebase_version " + version, null);
        }
        var fps = info.path("fps");
        if (!fps.isNumber() || fps.doubleValue() <= 0 || !Double.isFinite(fps.doubleValue())) {
            throw new IOException("meta/info.json 的 fps 无效");
        }
        features = features(info);
        readTasks(parquet);
        var root = store.resolve(new FileRef("meta/episodes", revision));
        if (!Files.isDirectory(root)) {
            throw new IOException("缺少 meta/episodes，无法确定轨迹边界");
        }
        try (var paths = Files.walk(root)) {
            for (var path : paths.filter(p -> p.toString().endsWith(".parquet")).sorted().toList()) {
                var meta = ref(store.sourceRoot().relativize(path).toString().replace('\\', '/'));
                try {
                    parquet.scan(store.resolve(meta), "SELECT * FROM read_parquet(?)", row -> readEntry(row, meta));
                } catch (SQLException e) {
                    throw new IOException(meta.path() + " 无法确定轨迹边界或读取轨迹字段 " + e.getMessage(), e);
                }
            }
        }
        if (entries.isEmpty()) {
            throw new IOException("meta/episodes 无轨迹记录，无法确定边界");
        }
    }

    static Map<String, Feature> features(JsonNode info) {
        var result = new LinkedHashMap<String, Feature>();
        for (var item : info.path("features").properties()) {
            var node = item.getValue();
            var shape = new ArrayList<Integer>();
            for (var size : node.path("shape")) {
                if (!size.isIntegralNumber() || !size.canConvertToInt() || size.intValue() <= 0) {
                    throw new IllegalArgumentException("无效的特征维度 " + item.getKey());
                }
                shape.add(size.intValue());
            }
            String dtype = node.path("dtype").asText("");
            if (shape.isEmpty() || dtype.isBlank()) {
                throw new IllegalArgumentException("缺少特征形状或类型 " + item.getKey());
            }
            result.put(item.getKey(), new Feature(dtype, shape));
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("meta/info.json 缺少 features");
        }
        return Map.copyOf(result);
    }

    private FileRef ref(String path) throws JobException {
        var file = new FileRef(path, revision);
        if (files.add(file) && !Files.isRegularFile(store.resolve(file))) {
            problems.add(new Problem(path, null, "缺少预期文件", false));
        }
        return file;
    }

    private void readTasks(Parquet parquet) throws SQLException, IOException {
        var path = store.resolve(ref("meta/tasks.parquet"));
        if (!Files.isRegularFile(path)) {
            return;
        }
        parquet.scan(path, "SELECT task_index, __index_level_0__ FROM read_parquet(?)", row -> {
            long id = Parquet.number(row, "task_index");
            String name = row.getString(2);
            if (name == null || name.isBlank() || tasks.put(id, name) != null || taskIds.put(name, id) != null) {
                throw new IOException("meta/tasks.parquet 任务名缺失或任务重复 " + id);
            }
        });
    }

    private void readEntry(ResultSet row, FileRef meta) throws SQLException, IOException {
        long number = Parquet.number(row, "episode_index");
        var id = new EpisodeId(source, revision, number);
        long from = Parquet.number(row, "dataset_from_index");
        long to = Parquet.number(row, "dataset_to_index");
        long length = Parquet.number(row, "length");
        if (from < 0 || to <= from || entries.containsKey(number)) {
            throw new IOException(meta.path() + " 轨迹 " + number + " 边界无效或编号重复");
        }
        var data = file(row, "data/", "data_path", "");
        var names = new ArrayList<String>();
        var columns = row.getMetaData();
        var available = new HashSet<String>();
        for (int i = 1; i <= columns.getColumnCount(); i++) {
            available.add(columns.getColumnLabel(i));
        }
        var taskList = available.contains("tasks") ? row.getArray("tasks") : null;
        if (taskList == null) {
            problems.add(new Problem(meta.path(), number, "缺少轨迹任务列表", false));
        } else {
            for (var item : (Object[]) taskList.getArray()) {
                if (!(item instanceof String name)) {
                    throw new IOException(meta.path() + " 轨迹 " + number + " 任务名无效");
                }
                names.add(name);
                if (!taskIds.containsKey(name)) {
                    problems.add(new Problem("meta/tasks.parquet", number, "任务表无法关联 " + name, false));
                }
            }
        }
        var cameras = new LinkedHashMap<String, Clip>();
        for (var feature : features.entrySet()) {
            if (!feature.getValue().dtype().equals("video")) {
                continue;
            }
            String camera = feature.getKey();
            String prefix = "videos/" + camera + "/";
            if (!available.contains(prefix + "chunk_index") || !available.contains(prefix + "file_index")
                    || row.getObject(prefix + "chunk_index") == null || row.getObject(prefix + "file_index") == null) {
                problems.add(new Problem(meta.path(), number, "缺少视频文件位置 " + camera, false));
                continue;
            }
            var video = file(row, prefix, "video_path", camera);
            var clip = new Clip(id, camera, video, seconds(row, available, prefix + "from_timestamp"),
                    seconds(row, available, prefix + "to_timestamp"));
            cameras.put(camera, clip);
            if (clip.media().isEmpty()) {
                problems.add(new Problem(video.path(), number, "缺少有效的片段时间 " + camera, false));
            }
        }
        entries.put(number, new Entry(id, meta, names, data, from, to, length, cameras));
    }

    private static Double seconds(ResultSet row, Set<String> columns, String name) throws SQLException {
        if (!columns.contains(name)) {
            return null;
        }
        double value = row.getDouble(name);
        return row.wasNull() || !Double.isFinite(value) ? null : value;
    }

    private FileRef file(ResultSet row, String prefix, String template, String camera) throws SQLException, IOException {
        long chunk = Parquet.number(row, prefix + "chunk_index");
        long file = Parquet.number(row, prefix + "file_index");
        String path = info.path(template).asText("")
                .replace("{chunk_index:03d}", String.format(Locale.ROOT, "%03d", chunk))
                .replace("{file_index:03d}", String.format(Locale.ROOT, "%03d", file))
                .replace("{video_key}", camera);
        if (chunk < 0 || file < 0 || path.isBlank() || path.contains("{") || path.contains("}")) {
            throw new IOException("无效的分片位置或路径模板 " + template);
        }
        return ref(path);
    }

    long count(String key) throws IOException {
        var value = info.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) {
            throw new IOException("meta/info.json 缺少有效的 " + key);
        }
        return value.longValue();
    }

    List<Episode> index() {
        var bases = new HashMap<FileRef, Long>();
        for (var item : entries.values()) {
            bases.merge(item.data, item.from, Math::min);
        }
        var index = new ArrayList<Episode>();
        for (var entry : entries.values()) {
            long start = bases.get(entry.data);
            var indices = entry.tasks.stream().map(taskIds::get).filter(Objects::nonNull).toList();
            index.add(new Episode(entry.id, entry.metadata, entry.tasks, indices, entry.data,
                    entry.from, entry.to, entry.length, entry.from - start, entry.to - start, entry.cameras));
        }
        return List.copyOf(index);
    }

    SourceManifest manifest() {
        var metadata = JSON.createObjectNode().put("source", source).put("revision", revision);
        metadata.set("info", info);
        metadata.set("tasks", JSON.valueToTree(tasks));
        return new SourceManifest(store.sourceRoot().toString(), List.copyOf(files), metadata);
    }
}
