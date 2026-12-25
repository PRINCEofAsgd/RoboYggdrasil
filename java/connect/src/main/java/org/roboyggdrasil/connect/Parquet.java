package org.roboyggdrasil.connect;

import org.roboyggdrasil.core.FrameRef;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.roboyggdrasil.connect.LeRobotDataset.*;

final class Parquet implements AutoCloseable {
    private final Connection connection;

    Parquet() throws SQLException {
        connection = DriverManager.getConnection("jdbc:duckdb:");
    }

    @FunctionalInterface
    interface RowReader {
        void read(ResultSet row) throws SQLException, IOException;
    }

    // 所有路径以参数传入。禁止通配匹配，确保行号仅对应清单中的单个本地文件。
    void scan(Path path, String sql, RowReader reader, long... bounds) throws SQLException, IOException {
        String file = path.toString();
        if (file.contains("*") || file.contains("?") || file.contains("[")) {
            throw new IOException("Parquet 输入路径不支持通配符");
        }
        try (var query = connection.prepareStatement(sql)) {
            query.setString(1, file);
            for (int i = 0; i < bounds.length; i++) {
                query.setLong(i + 2, bounds[i]);
            }
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    reader.read(rows);
                }
            }
        }
    }

    List<Frame> frames(Path path, Episode ep, Map<String, Feature> features) throws SQLException, IOException {
        var frames = new ArrayList<Frame>();
        scan(path, """
                SELECT file_row_number, episode_index, frame_index, "timestamp", "observation.state", action
                FROM read_parquet(?, file_row_number=true)
                WHERE file_row_number >= ? AND file_row_number < ?
                ORDER BY file_row_number
                """, row -> {
            long physical = number(row, "file_row_number");
            if (physical != ep.startRow() + frames.size() || number(row, "episode_index") != ep.id().episodeIndex()) {
                throw new IOException("实际行与索引不符 " + physical);
            }
            double time = row.getDouble("timestamp");
            if (row.wasNull()) {
                throw new IOException("缺少时间戳 " + physical);
            }
            var ref = new FrameRef(ep.id(), ep.data(), physical, number(row, "frame_index"), time);
            frames.add(new Frame(ref, vector(row, "observation.state"), vector(row, "action"), features));
        }, ep.startRow(), ep.endRow());
        if (frames.size() != ep.endRow() - ep.startRow()) {
            throw new IOException("实际行数不足");
        }
        return List.copyOf(frames);
    }

    static long number(ResultSet row, String column) throws SQLException {
        long value = row.getLong(column);
        if (row.wasNull()) {
            throw new SQLException("缺少必需值 " + column);
        }
        return value;
    }

    private static List<Double> vector(ResultSet row, String name) throws SQLException {
        var array = row.getArray(name);
        if (array == null) {
            throw new SQLException("缺少向量 " + name);
        }
        var result = new ArrayList<Double>();
        for (Object item : (Object[]) array.getArray()) {
            if (!(item instanceof Number value)) {
                throw new SQLException("向量维度非数字 " + name);
            }
            result.add(value.doubleValue());
        }
        return List.copyOf(result);
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
