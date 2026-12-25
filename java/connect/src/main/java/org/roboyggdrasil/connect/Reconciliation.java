package org.roboyggdrasil.connect;

import org.roboyggdrasil.core.FileRef;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

import static org.roboyggdrasil.connect.LeRobotDataset.*;

/** 每个分片只扫描一次归属列，按实际物理行检查声明的区间，并独立统计实际规模。 */
final class Reconciliation {
    private final List<Problem> problems;
    private final Map<String, Shard> shards = new LinkedHashMap<>();
    private final Set<Long> actualIds = new HashSet<>();

    Reconciliation(List<Problem> problems) {
        this.problems = new ArrayList<>(problems);
    }

    Summary check(Parquet parquet, LocalStore store, List<Episode> episodes,
                  long declaredEpisodes, long declaredFrames) throws IOException {
        var sorted = episodes.stream().sorted(Comparator.comparingLong(Episode::globalStart)).toList();
        Episode previous = null;
        for (var ep : sorted) {
            if (previous != null && ep.globalStart() < previous.globalEnd()) {
                conflict(previous, "全局区间重叠，涉及轨迹 " + ep.id().episodeIndex());
                conflict(ep, "全局区间重叠，涉及轨迹 " + previous.id().episodeIndex());
            } else if (previous != null && ep.globalStart() > previous.globalEnd()) {
                problems.add(new Problem(ep.data().path(), ep.id().episodeIndex(),
                        "轨迹前存在未索引的全局区间 [" + previous.globalEnd() + ", " + ep.globalStart() + ")", false));
            }
            if (previous == null || ep.globalEnd() > previous.globalEnd()) {
                previous = ep;
            }
        }
        var groups = sorted.stream().collect(Collectors.groupingBy(Episode::data,
                LinkedHashMap::new, Collectors.toList()));
        for (var entry : groups.entrySet()) {
            checkShard(parquet, store, entry.getKey(), entry.getValue());
        }
        long frames = shards.values().stream().mapToLong(Shard::rows).sum();
        if (declaredEpisodes != actualIds.size() || declaredEpisodes != episodes.size()) {
            problems.add(new Problem("meta/info.json", null, "轨迹数不符，声明 " + declaredEpisodes
                    + "，索引 " + episodes.size() + "，实际 " + actualIds.size(), false));
        }
        if (declaredFrames != frames) {
            problems.add(new Problem("meta/info.json", null,
                    "总帧数不符，声明 " + declaredFrames + "，实际 " + frames, false));
        }
        return new Summary(declaredEpisodes, actualIds.size(), declaredFrames, frames, shards, problems);
    }

    private void conflict(Episode ep, String reason) {
        problems.add(new Problem(ep.data().path(), ep.id().episodeIndex(), reason, true));
    }

    private void checkShard(Parquet parquet, LocalStore store, FileRef file, List<Episode> group)
            throws IOException {
        var path = store.resolve(file);
        long base = group.getFirst().globalStart();
        if (!Files.isRegularFile(path)) {
            group.forEach(ep -> conflict(ep, "数据文件缺失"));
            return;
        }
        var counts = new TreeMap<Long, Long>();
        var mismatches = new HashMap<Long, String>();
        class Cursor {
            int current;
            long rows;

            void accept(long row, Long id) {
                rows++;
                if (id != null) {
                    counts.merge(id, 1L, Long::sum);
                }
                while (current < group.size() && group.get(current).endRow() <= row) {
                    current++;
                }
                if (current == group.size() || row < group.get(current).startRow()) {
                    mismatches.putIfAbsent(id, "行 " + row + " 未被区间覆盖");
                    return;
                }
                long expected = group.get(current).id().episodeIndex();
                if (id == null) {
                    mismatches.putIfAbsent(expected, "文件行 " + row + " 缺少轨迹编号");
                } else if (id != expected) {
                    mismatches.putIfAbsent(expected, "文件行 " + row + " 实际属于轨迹 " + id);
                }
            }
        }
        var cursor = new Cursor();
        try {
            parquet.scan(path, """
                    SELECT file_row_number, episode_index FROM read_parquet(?, file_row_number=true)
                    ORDER BY file_row_number
                    """, row -> {
                long physical = row.getLong(1);
                long id = row.getLong(2);
                cursor.accept(physical, row.wasNull() ? null : id);
            });
        } catch (SQLException e) {
            group.forEach(ep -> conflict(ep, "无法核对 Parquet 行数与 episode_index"));
            return;
        }
        shards.put(file.path(), new Shard(base, cursor.rows, counts));
        actualIds.addAll(counts.keySet());
        long expectedRows = group.stream().mapToLong(Episode::endRow).max().orElseThrow();
        if (cursor.rows != expectedRows) {
            problems.add(new Problem(file.path(), null, "分片行数不符，声明 " + expectedRows
                    + "，实际 " + cursor.rows, false));
        }
        var unknown = new TreeSet<>(counts.keySet());
        for (var ep : group) {
            long id = ep.id().episodeIndex();
            unknown.remove(id);
            long actual = counts.getOrDefault(id, 0L);
            long range = ep.endRow() - ep.startRow();
            if (mismatches.containsKey(id)) {
                conflict(ep, mismatches.get(id));
            }
            if (ep.endRow() > cursor.rows || actual != ep.declaredLength() || range != ep.declaredLength()) {
                conflict(ep, "行数或边界冲突，声明 " + ep.declaredLength() + "，区间 [" + ep.startRow()
                        + ", " + ep.endRow() + ")，实际 " + actual);
            }
        }
        for (long id : unknown) {
            problems.add(new Problem(file.path(), id, "分片中存在未索引轨迹，实际 " + counts.get(id) + " 行", false));
        }
    }
}
