package org.roboyggdrasil.quality;

import org.roboyggdrasil.connect.LeRobotDataset;
import org.roboyggdrasil.connect.Samples;
import org.roboyggdrasil.connect.Samples.Row;
import org.roboyggdrasil.core.FileRef;
import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.store.local.LocalStore;

import java.nio.file.Path;
import java.util.*;

import static org.roboyggdrasil.quality.Report.*;

/** 单条轨迹的一次规则执行，已发现的证据和未完成原因分别记录。 */
public final class Review {
    public record Input(LeRobotDataset dataset, LeRobotDataset.Episode episode, Samples samples,
                        String readFailure, double fps, MediaProbe probe) {
        public Path resolve(FileRef ref) throws JobException {
            return LocalStore.resolve(Path.of(dataset.manifest().sourceRoot()), ref);
        }
    }

    final Input input;
    final Rule.Definition rule;
    final List<Finding> findings = new ArrayList<>();
    final List<Probe> probes = new ArrayList<>();
    private final Set<String> incomplete = new LinkedHashSet<>();
    private String notApplicable;

    Review(Input input, Rule.Definition rule) {
        this.input = input;
        this.rule = rule;
    }

    public Input input() { return input; }
    public List<Row> rows() { return input.samples.rows(); }
    public void incomplete(String reason) { incomplete.add(reason); }
    public void notApplicable(String reason) { notApplicable = reason; }

    public void add(String type, String field, Integer dimension, String camera, FileRef file,
                    Row previous, Row row, Object expected, Object actual) {
        var id = input.episode.id();
        findings.add(new Finding(id.source(), id.revision(), id.episodeIndex(), file.path(),
                row == null ? null : row.row(), row == null ? null : row.frame(),
                previous == null ? null : previous.row(), previous == null ? null : previous.frame(),
                rule.id(), rule.version(), type.equals("interval") ? "WARNING" : "ERROR",
                type, field, dimension, camera, String.valueOf(expected), String.valueOf(actual)));
    }

    void data(String type, String field, Integer dim, Row previous, Row row, Object expected, Object actual) {
        add(type, field, dim, null, input.episode.data(), previous, row, expected, actual);
    }

    Coverage result() {
        Status status = !incomplete.isEmpty() ? Status.INCOMPLETE :
                notApplicable != null ? Status.NOT_APPLICABLE : findings.isEmpty() ? Status.PASS : Status.ISSUES;
        String reason = !incomplete.isEmpty() ? String.join("，", incomplete)
                : notApplicable != null ? notApplicable : rule.id().equals("Q05") ? "仅核对片段覆盖与首末探测点" : "";
        return new Coverage(input.episode.id().episodeIndex(), rule.id(), status, reason, List.copyOf(probes));
    }
}
