package org.roboyggdrasil.quality;

import org.roboyggdrasil.connect.LeRobotDataset;
import org.roboyggdrasil.connect.Samples;
import org.roboyggdrasil.core.Job;
import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

import static org.roboyggdrasil.quality.Report.*;

public final class Quality {
    private Quality() {}

    public static Job.Checked run(Job.Check request, MediaProbe probe) throws JobException {
        var manifest = Path.of(request.manifest()).toAbsolutePath().normalize();
        var dataset = LeRobotDataset.open(manifest);
        Path output = Path.of(request.reportDirectory()).toAbsolutePath().normalize();
        if (output.getParent() == null) throw Rules.invalid("需要独立的报告目录");
        var rules = Rules.select(request);
        long start = request.fromEpisode(), stop = request.toEpisode();
        if (stop - start > dataset.episodes().size()) throw Rules.invalid("轨迹范围越界");
        for (long id = start; id < stop; id++) {
            if (!dataset.episodes().containsKey(id)) throw Rules.invalid("未知轨迹 " + id);
        }
        var store = new LocalStore(Path.of(dataset.manifest().sourceRoot()), output.getParent());
        var metadata = dataset.manifest().metadata();
        var definitions = rules.stream().map(Rule::definition).toList();
        double fps = metadata.at("/info/fps").asDouble();
        var checks = new ArrayList<Coverage>();
        var findings = new ArrayList<Finding>();
        var started = Instant.now();
        long frames = 0;
        for (long id = start; id < stop; id++) {
            var ep = dataset.episodes().get(id);
            Samples samples = new Samples(Map.of(), List.of());
            String failure = null;
            try {
                samples = Samples.read(dataset, id);
                frames += samples.rows().size();
            } catch (JobException e) {
                failure = e.getMessage();
            }
            var input = new Review.Input(dataset, ep, samples, failure, fps, probe);
            for (var rule : rules) {
                var review = new Review(input, rule.definition());
                if (Thread.currentThread().isInterrupted()) review.incomplete("作业中断");
                else if (failure != null && !rule.definition().id().equals("Q01")) review.incomplete(failure);
                else rule.evaluate(review);
                checks.add(review.result());
                findings.addAll(review.findings);
            }
        }
        String digest;
        try {
            digest = Report.digest(Report.JSON.writeValueAsBytes(definitions));
        } catch (IOException e) {
            throw new JobException(Job.ErrorCode.OUTPUT_IO, "无法生成规则摘要", e);
        }
        var run = new Run(1, UUID.randomUUID().toString(), started.toString(),
                Instant.now().toEpochMilli() - started.toEpochMilli(), manifest.toString(),
                metadata.path("source").asText(), metadata.path("revision").asText(), start, stop, fps,
                request.ruleVersion(), definitions, digest, Map.of("java", Runtime.version().toString(),
                "os", System.getProperty("os.name"), "arch", System.getProperty("os.arch"),
                "mediaProbe", probe.environment()));
        var report = new Report(run, checks, findings, summarize(frames, checks, findings));
        var path = report.publish(store, output.getFileName().toString());
        return new Job.Checked(1, path.toString(), findings.size());
    }
}
