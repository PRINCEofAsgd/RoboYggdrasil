package org.roboyggdrasil.quality;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;

import static org.roboyggdrasil.core.Job.ErrorCode.*;

public record Report(Run run, List<Coverage> coverage, List<Finding> findings, Summary summary) {
    static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private static final List<String> FILES = List.of("run.json", "coverage.json", "findings.jsonl", "summary.json");

    public enum Status {
        PASS, ISSUES, INCOMPLETE, NOT_APPLICABLE;

        public boolean completed() {
            return this == PASS || this == ISSUES;
        }
    }

    public record Run(int formatVersion, String runId, String startedAt, long elapsedMs,
                      String manifest, String source, String revision, long fromEpisode, long toEpisode,
                      double fps, String ruleVersion, List<Rule.Definition> rules, String ruleDigest,
                      Map<String, String> environment) {}

    public record Probe(String camera, long targetUs, Long actualUs, Long durationUs) {}
    public record Coverage(long episode, String rule, Status status, String reason, List<Probe> probes) {}
    public record Finding(String source, String revision, long episode, String path,
                          Long row, Long frame, Long previousRow, Long previousFrame,
                          String rule, String version, String severity, String type, String field,
                          Integer dimension, String camera, String expected, String actual) {}

    public record Summary(long episodes, long frames, long required, long completed, long passed,
                          Double coverageRate, Double passRate, long findingCount,
                          Map<String, Long> byRule, Map<Status, Long> states) {}

    static Summary summarize(long frames, List<Coverage> checks, List<Finding> findings) {
        var blocked = findings.stream().filter(f -> f.severity.equals("ERROR"))
                .map(Finding::episode).collect(Collectors.toSet());
        var episodes = checks.stream().collect(Collectors.groupingBy(Coverage::episode));
        long required = 0, completed = 0, passed = 0;
        for (var group : episodes.entrySet()) {
            var applicable = group.getValue().stream().filter(c -> c.status != Status.NOT_APPLICABLE).toList();
            if (applicable.isEmpty()) continue;
            required++;
            if (applicable.stream().allMatch(c -> c.status.completed())) {
                completed++;
                if (!blocked.contains(group.getKey())) passed++;
            }
        }
        var states = new EnumMap<Status, Long>(Status.class);
        for (var status : Status.values()) states.put(status, 0L);
        checks.forEach(c -> states.merge(c.status, 1L, Long::sum));
        var byRule = new TreeMap<String, Long>();
        checks.forEach(c -> byRule.put(c.rule, 0L));
        findings.forEach(f -> byRule.merge(f.rule, 1L, Long::sum));
        return new Summary(episodes.size(), frames, required, completed, passed,
                required == 0 ? null : (double) completed / required,
                completed == 0 ? null : (double) passed / completed, findings.size(), byRule, states);
    }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> hashes(Path root) throws IOException {
        var hashes = new TreeMap<String, String>();
        for (String file : FILES) {
            Path path = root.resolve(file);
            if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) throw new IOException(file);
            hashes.put(file, digest(Files.readAllBytes(path)));
        }
        return hashes;
    }

    Path publish(LocalStore store, String name) throws JobException {
        // 零异常时 JSONL 必须是空文件，完整性由最后写入的摘要验证。
        return store.publish(name, List.of("complete.json"), stage -> {
            JSON.writeValue(stage.resolve("run.json").toFile(), run);
            JSON.writeValue(stage.resolve("coverage.json").toFile(), coverage);
            try (var writer = Files.newBufferedWriter(stage.resolve("findings.jsonl"))) {
                for (var finding : findings) {
                    writer.write(JSON.writeValueAsString(finding));
                    writer.newLine();
                }
            }
            JSON.writeValue(stage.resolve("summary.json").toFile(), summary);
            JSON.writeValue(stage.resolve("complete.json").toFile(), hashes(stage));
        });
    }

    public static Report open(Path root) throws JobException {
        try {
            if (root.getFileName() == null || root.getFileName().toString().startsWith(".pending-")
                    || !Files.isRegularFile(root.resolve("complete.json"), java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    || !JSON.valueToTree(hashes(root)).equals(JSON.readTree(root.resolve("complete.json").toFile()))) {
                throw new IOException("完整性校验失败");
            }
            var run = JSON.readValue(root.resolve("run.json").toFile(), Run.class);
            var coverage = List.of(JSON.readValue(root.resolve("coverage.json").toFile(), Coverage[].class));
            var summary = JSON.readValue(root.resolve("summary.json").toFile(), Summary.class);
            var findings = new ArrayList<Finding>();
            try (var reader = Files.newBufferedReader(root.resolve("findings.jsonl"))) {
                for (String line; (line = reader.readLine()) != null;) findings.add(JSON.readValue(line, Finding.class));
            }
            if (run.formatVersion != 1 || coverage.size() != (run.toEpisode - run.fromEpisode) * run.rules.size()
                    || !summarize(summary.frames, coverage, findings).equals(summary)) {
                throw new IOException("报告汇总不一致");
            }
            return new Report(run, coverage, List.copyOf(findings), summary);
        } catch (IOException | IllegalArgumentException | NullPointerException e) {
            throw new JobException(INPUT_UNREADABLE, "报告未完成、损坏或格式不支持", e);
        }
    }
}
