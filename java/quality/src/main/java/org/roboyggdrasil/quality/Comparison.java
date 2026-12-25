package org.roboyggdrasil.quality;

import org.roboyggdrasil.core.JobException;

import java.util.*;

import static org.roboyggdrasil.quality.Report.*;

public record Comparison(List<Finding> added, List<Finding> resolved, List<Finding> persistent,
                         List<Finding> incomparable, List<Change> coverageChanges,
                         List<Configuration> configurationChanges) {
    public record Change(long episode, String rule, Status before, Status after) {}
    public record Configuration(String rule, Rule.Definition before, Rule.Definition after) {}
    private record Check(long episode, String rule) {}
    private record Key(long episode, String file, Long row, Long previousRow, String rule, String type,
                       String field, Integer dimension, String camera) {
        Key(Finding f) {
            this(f.episode(), f.path(), f.row(), f.previousRow(), f.rule(), f.type(), f.field(), f.dimension(), f.camera());
        }
    }

    public static Comparison compare(Report before, Report after) throws JobException {
        if (!before.run().source().equals(after.run().source()) || !before.run().revision().equals(after.run().revision())) {
            throw Rules.invalid("报告来源或修订不同，无法比较");
        }
        var oldRules = new TreeMap<String, Rule.Definition>();
        var newRules = new TreeMap<String, Rule.Definition>();
        before.run().rules().forEach(d -> oldRules.put(d.id(), d));
        after.run().rules().forEach(d -> newRules.put(d.id(), d));
        var config = new ArrayList<Configuration>();
        for (String id : union(oldRules, newRules)) {
            if (!Objects.equals(oldRules.get(id), newRules.get(id))) {
                config.add(new Configuration(id, oldRules.get(id), newRules.get(id)));
            }
        }
        var left = statuses(before);
        var right = statuses(after);
        var changes = new ArrayList<Change>();
        var comparable = new HashSet<Check>();
        for (var key : union(left, right)) {
            var a = left.get(key);
            var b = right.get(key);
            if (a != b) changes.add(new Change(key.episode, key.rule, a, b));
            if (a != null && b != null && a.completed() && b.completed()) comparable.add(key);
        }
        var unknown = new ArrayList<Finding>();
        var previous = index(before, comparable, unknown);
        var current = index(after, comparable, unknown);
        var added = new ArrayList<Finding>();
        var resolved = new ArrayList<Finding>();
        var persistent = new ArrayList<Finding>();
        for (var key : union(previous, current)) {
            if (!previous.containsKey(key)) added.add(current.get(key));
            else if (!current.containsKey(key)) resolved.add(previous.get(key));
            else persistent.add(current.get(key));
        }
        return new Comparison(added, resolved, persistent, unknown, changes, config);
    }

    private static <K> Set<K> union(Map<K, ?> a, Map<K, ?> b) {
        var keys = new LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        return keys;
    }

    private static Map<Check, Status> statuses(Report report) {
        var result = new LinkedHashMap<Check, Status>();
        report.coverage().forEach(c -> result.put(new Check(c.episode(), c.rule()), c.status()));
        return result;
    }

    private static Map<Key, Finding> index(Report report, Set<Check> comparable, List<Finding> unknown) {
        var result = new LinkedHashMap<Key, Finding>();
        for (var f : report.findings()) {
            if (comparable.contains(new Check(f.episode(), f.rule()))) result.put(new Key(f), f);
            else unknown.add(f);
        }
        return result;
    }
}
