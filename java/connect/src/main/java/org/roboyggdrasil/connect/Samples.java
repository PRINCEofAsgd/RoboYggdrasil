package org.roboyggdrasil.connect;

import org.roboyggdrasil.core.JobException;
import org.roboyggdrasil.store.local.LocalStore;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.roboyggdrasil.core.Job.ErrorCode.INPUT_UNREADABLE;

/** 质检与复核的容错读取。物理行和轨迹归属必须可信，损坏的特征单独标为空。 */
public record Samples(Map<String, String> types, List<Row> rows) {
    public record Row(long row, Long frame, Double seconds, List<Double> state, List<Double> action) {}

    public static Samples read(LeRobotDataset dataset, long number) throws JobException {
        var ep = dataset.readable(number);
        var path = LocalStore.resolve(Path.of(dataset.manifest().sourceRoot()), ep.data());
        var types = new LinkedHashMap<String, String>();
        var rows = new ArrayList<Row>();
        try (var parquet = new Parquet()) {
            parquet.scan(path, """
                    SELECT * FROM read_parquet(?, file_row_number=true)
                    WHERE file_row_number >= ? AND file_row_number < ? ORDER BY file_row_number
                    """, rs -> {
                if (types.isEmpty()) {
                    var meta = rs.getMetaData();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        types.put(meta.getColumnLabel(i), meta.getColumnTypeName(i));
                    }
                }
                long row = Parquet.number(rs, "file_row_number");
                if (row != ep.startRow() + rows.size() || Parquet.number(rs, "episode_index") != number) {
                    throw new IOException("行归属变化");
                }
                var frame = value(rs, types, "frame_index");
                var time = value(rs, types, "timestamp");
                rows.add(new Row(row, frame instanceof Number n ? n.longValue() : null,
                        time instanceof Number n ? n.doubleValue() : null,
                        vector(value(rs, types, "observation.state")), vector(value(rs, types, "action"))));
            }, ep.startRow(), ep.endRow());
            if (rows.size() != ep.endRow() - ep.startRow()) {
                throw new IOException("区间截断");
            }
            return new Samples(Map.copyOf(types), List.copyOf(rows));
        } catch (IOException | SQLException e) {
            throw new JobException(INPUT_UNREADABLE, "无法核对轨迹行与列 " + ep.data().path(), e);
        }
    }

    private static Object value(ResultSet row, Map<String, String> types, String key) throws SQLException {
        return types.containsKey(key) ? row.getObject(key) : null;
    }

    private static List<Double> vector(Object value) throws SQLException {
        if (!(value instanceof java.sql.Array array)) return null;
        var numbers = new ArrayList<Double>();
        for (Object item : (Object[]) array.getArray()) {
            numbers.add(item instanceof Number n ? n.doubleValue() : null);
        }
        return Collections.unmodifiableList(numbers);
    }
}
