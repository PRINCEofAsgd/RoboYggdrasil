package org.roboyggdrasil.quality;

import com.fasterxml.jackson.databind.JsonNode;
import org.roboyggdrasil.connect.LeRobotDataset.Clip;
import org.roboyggdrasil.connect.Samples.Row;
import org.roboyggdrasil.core.*;

import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;

import static org.roboyggdrasil.core.Job.ErrorCode.INVALID_REQUEST;

final class Rules {
    private record Builtin(Definition definition, Consumer<Review> check) implements Rule {
        public void evaluate(Review review) { check.accept(review); }
    }

    private static Rule rule(String id, String condition, Consumer<Review> check, String... fields) {
        return new Builtin(new Rule.Definition(id, "v1", condition, List.of(fields), Map.of()), check);
    }

    static List<Rule> select(Job.Check request) throws JobException {
        JsonNode options = request.parameters();
        if (!request.ruleVersion().equals("v1")) throw invalid("未知规则版本 " + request.ruleVersion());
        for (var option : options.properties()) {
            String key = option.getKey();
            if (!Set.of("rules", "Q03").contains(key)) throw invalid("未知参数 " + key);
        }
        var q03 = options.path("Q03");
        var tolerance = q03.path("toleranceUs");
        if (!q03.isMissingNode() && (!q03.isObject() || q03.size() != 1
                || !tolerance.isIntegralNumber() || !tolerance.canConvertToLong() || tolerance.longValue() < 0)) {
            throw invalid("Q03.toleranceUs 必须是非负整数微秒");
        }
        var available = List.of(
                rule("Q01", "所有轨迹", Rules::structure, "清单", "features"),
                rule("Q02", "至少两行", Rules::sequence, "frame_index"),
                new Builtin(new Rule.Definition("Q03", "v1", "时间与固定频率", List.of("timestamp", "fps"),
                        Map.of("toleranceUs", tolerance.asLong(1000))), Rules::timestamps),
                rule("Q04", "状态或动作向量", Rules::values, "observation.state", "action"),
                rule("Q05", "存在视频特征", Rules::video, "timestamp", "fps", "video"));
        if (!options.has("rules")) return available;
        var ids = options.get("rules");
        if (!ids.isArray() || ids.isEmpty()) throw invalid("rules 需要非空规则列表");
        var selected = new LinkedHashSet<Rule>();
        for (var id : ids) {
            var item = available.stream().filter(r -> r.definition().id().equals(id.asText())).findFirst()
                    .orElseThrow(() -> invalid("未知规则 " + id));
            if (!selected.add(item)) throw invalid("重复规则 " + id);
        }
        if (!q03.isMissingNode() && selected.stream().noneMatch(r -> r.definition().id().equals("Q03"))) {
            throw invalid("未选择 Q03");
        }
        return List.copyOf(selected);
    }

    static JobException invalid(String message) { return new JobException(INVALID_REQUEST, message, null); }

    private static void structure(Review r) {
        var in = r.input;
        var ep = in.episode();
        var required = new LinkedHashMap<FileRef, String>();
        for (var f : in.dataset().manifest().files()) {
            if (f.path().equals("meta/info.json") || f.path().equals("meta/tasks.parquet")) required.put(f, null);
        }
        required.put(ep.metadata(), null);
        required.put(ep.data(), null);
        ep.cameras().forEach((camera, clip) -> required.put(clip.file(), camera));
        for (var entry : required.entrySet()) {
            var file = entry.getKey();
            try {
                var path = in.resolve(file);
                if (Files.isRegularFile(path) && Files.isReadable(path)) continue;
            } catch (JobException ignored) {
                // 无法安全解析的文件同样不能作为可用输入。
            }
            r.add("missing_file", "file", null, entry.getValue(), file, null, null, "可读文件", "缺失或不可读");
        }
        if (in.readFailure() != null) {
            r.incomplete(in.readFailure());
            return;
        }
        var columns = in.samples().types();
        var expected = new TreeMap<>(in.dataset().features());
        for (var entry : expected.entrySet()) {
            String key = entry.getKey();
            var feature = entry.getValue();
            if (feature.dtype().equals("video")) {
                if (!ep.cameras().containsKey(key)) {
                    r.add("missing_camera", key, null, key, ep.metadata(), null, null, "片段引用", "缺失");
                }
                continue;
            }
            String type = switch (feature.dtype()) {
                case "float32" -> "FLOAT";
                case "float64" -> "DOUBLE";
                case "int64" -> "BIGINT";
                case "int32" -> "INTEGER";
                case "bool" -> "BOOLEAN";
                default -> feature.dtype().toUpperCase(Locale.ROOT);
            };
            boolean vector = key.equals("observation.state") || key.equals("action");
            if (vector) type += "[]";
            if (!columns.containsKey(key)) {
                r.data("missing_column", key, null, null, null, type, "缺失");
                continue;
            }
            if (!type.equals(columns.get(key))) r.data("dtype", key, null, null, null, type, columns.get(key));
            for (Row row : r.rows()) {
                if (vector) {
                    var values = key.equals("action") ? row.action() : row.state();
                    if (values == null || !feature.shape().equals(List.of(values.size()))) {
                        r.data("shape", key, null, null, row, feature.shape(), values == null ? "空" : List.of(values.size()));
                    } else if (values.stream().anyMatch(Objects::isNull)) {
                        r.data("null_value", key, null, null, row, "数值向量", "存在空维度");
                    }
                } else if ((key.equals("frame_index") && row.frame() == null)
                        || (key.equals("timestamp") && row.seconds() == null)) {
                    r.data("null_value", key, null, null, row, type, "空");
                }
            }
        }
    }

    private static void sequence(Review r) {
        if (r.rows().size() < 2) {
            r.notApplicable("不足两行");
            return;
        }
        Row previous = null;
        for (var row : r.rows()) {
            if (row.frame() == null) r.incomplete("缺少原帧号");
            else if (previous != null && previous.frame() != null) {
                long a = previous.frame(), b = row.frame();
                String kind = b == a ? "duplicate" : b < a ? "reverse" : b == a + 1 ? null : "gap";
                if (kind != null) r.data(kind, "frame_index", null, previous, row, "相邻递增 1", a + " → " + b);
            }
            previous = row;
        }
    }

    private static boolean finite(Double value) { return value != null && Double.isFinite(value); }

    private static void timestamps(Review r) {
        long tolerance = r.rule.parameters().get("toleranceUs");
        double expected = 1_000_000.0 / r.input.fps();
        Row previous = null;
        for (var row : r.rows()) {
            Double t = row.seconds();
            if (t == null) r.incomplete("缺少时间戳");
            else if (!finite(t)) r.data("non_finite", "timestamp", null, null, row, "有限秒值", t);
            else if (previous != null && finite(previous.seconds())) {
                double delta = (t - previous.seconds()) * 1_000_000;
                if (delta <= 0) {
                    r.data(delta == 0 ? "duplicate" : "reverse", "timestamp", null, previous, row, "> 0 µs", delta + " µs");
                }
                if (Math.abs(delta - expected) > tolerance + 1e-6) {
                    r.data("interval", "timestamp", null, previous, row, expected + " ± " + tolerance + " µs", delta + " µs");
                }
            }
            previous = row;
        }
    }

    private static void values(Review r) {
        var definitions = r.input.dataset().manifest().metadata().path("info").path("features");
        boolean applicable = false;
        for (String key : List.of("observation.state", "action")) {
            var feature = r.input.dataset().features().get(key);
            if (feature == null) continue;
            applicable = true;
            var spec = definitions.path(key);
            for (var row : r.rows()) {
                var values = key.equals("action") ? row.action() : row.state();
                if (values == null || !feature.shape().equals(List.of(values.size()))) {
                    r.incomplete(key + " 缺失或形状错误");
                    continue;
                }
                for (int i = 0; i < values.size(); i++) {
                    var value = values.get(i);
                    if (value == null) r.incomplete(key + " 存在空维度");
                    else if (!finite(value)) r.data("non_finite", key, i, null, row, "有限值", value);
                    else {
                        var min = bound(spec.path("min"), i);
                        var max = bound(spec.path("max"), i);
                        if ((min != null && value < min) || (max != null && value > max)) {
                            r.data("range", key, i, null, row, "[" + min + ", " + max + "]", value);
                        }
                    }
                }
            }
        }
        if (!applicable) r.notApplicable("未声明状态或动作");
    }

    private static Double bound(JsonNode node, int i) {
        var value = node.isArray() ? node.path(i) : node;
        return value.isNumber() ? value.doubleValue() : null;
    }

    private static void video(Review r) {
        if (r.input.dataset().features().values().stream().noneMatch(f -> f.dtype().equals("video"))) {
            r.notApplicable("无视频特征");
            return;
        }
        for (var feature : new TreeMap<>(r.input.dataset().features()).entrySet()) {
            if (!feature.getValue().dtype().equals("video")) continue;
            var clip = r.input.episode().cameras().get(feature.getKey());
            if (clip == null || clip.media().isEmpty()) {
                r.incomplete(feature.getKey() + " 缺少片段映射");
                continue;
            }
            checkClip(r, clip);
        }
    }

    private static void checkClip(Review r, Clip clip) {
        var first = r.rows().getFirst();
        var last = r.rows().getLast();
        long period = Math.round(1_000_000 / r.input.fps());
        if (!finite(first.seconds()) || !finite(last.seconds()) || last.seconds() < first.seconds()) {
            r.incomplete(clip.camera() + " 首末时间不可对齐");
            return;
        }
        long start = clip.startUs(), end = clip.endUs();
        long sample = start + Math.round((last.seconds() - first.seconds()) * 1_000_000);
        // float32 原时间会带来微秒级舍入误差。
        if (sample + period > end + 2) {
            r.add("sample_coverage", "endUs", null, clip.camera(), clip.file(), first, last, sample + period, end);
        }
        try {
            var path = r.input.resolve(clip.file());
            if (!Files.isRegularFile(path)) {
                r.incomplete(clip.camera() + " 视频缺失");
                return;
            }
            var video = r.input.probe().inspect(path);
            boolean truncated = video.durationUs() != null && video.durationUs() + 2 < end;
            if (truncated) {
                r.add("truncated", "durationUs", null, clip.camera(), clip.file(), null, last, end, video.durationUs());
            }
            if (video.failure() != null) r.incomplete(clip.camera() + " " + video.failure());
            if (video.durationUs() == null) r.incomplete(clip.camera() + " 时长未知");
            for (long target : new long[]{start, Math.max(start, end - period)}) {
                var actual = video.nearest(target, start, end);
                r.probes.add(new Report.Probe(clip.camera(), target, actual, video.durationUs()));
                if (!truncated && (actual == null || Math.abs(actual - target) > period)) {
                    r.incomplete(clip.camera() + " 无法确认首末画面");
                }
            }
        } catch (JobException e) {
            r.incomplete(e.getMessage());
        }
    }
}
