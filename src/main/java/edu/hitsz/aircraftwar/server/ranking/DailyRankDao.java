package edu.hitsz.aircraftwar.server.ranking;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 每日挑战日榜的 SQLite 访问对象（S5）。
 *
 * <p>与 {@link RankingDao} 共用 {@code ranks.db} 文件，但表独立：
 * {@code rank} 是全服总榜，{@code daily_rank} 带 {@code day} 列，按日切分。
 * 拆分而不是在 {@code rank} 上加列，原因有两个：①总榜查询不必带 {@code day IS NULL} 条件；
 * ②日榜将来若要做"每人每天只取最高"时，索引与 SQL 都更直接。
 *
 * <p>排序与 LIMIT 仍在 SQL 里做（同 S4 口径）：客户端只拿 Top N，不重排。
 */
public final class DailyRankDao {

    private static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS daily_rank ("
            + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "day TEXT NOT NULL,"
            + "name TEXT NOT NULL,"
            + "score INTEGER NOT NULL,"
            + "difficulty INTEGER NOT NULL DEFAULT 0,"
            + "record_time INTEGER NOT NULL)";

    private static final String CREATE_INDEX = "CREATE INDEX IF NOT EXISTS idx_daily_rank_day "
            + "ON daily_rank(day, score DESC, record_time ASC)";

    private final String path;

    public DailyRankDao(String path) {
        this.path = path;
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("缺少 sqlite-jdbc 依赖", e);
        }
        ensureTable();
    }

    private void ensureTable() {
        try (Connection connection = open();
             Statement statement = connection.createStatement()) {
            statement.execute(CREATE_TABLE);
            statement.execute(CREATE_INDEX);
        } catch (SQLException e) {
            throw new IllegalStateException("初始化 daily_rank 表失败: " + path, e);
        }
    }

    public synchronized void insert(String day, RankEntry entry) {
        String sql = "INSERT INTO daily_rank(day, name, score, difficulty, record_time) "
                + "VALUES(?,?,?,?,?)";
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, day);
            statement.setString(2, entry.name());
            statement.setInt(3, entry.score());
            statement.setInt(4, entry.difficulty());
            statement.setLong(5, entry.recordTime());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("写入日榜失败 day=" + day, e);
        }
    }

    /**
     * 按日取榜：同一玩家只保留当天最高分（同分取更早的一局）。
     *
     * <p>用窗口函数而不是先 GROUP BY 再 JOIN：SQLite 3.25+ 支持
     * {@code ROW_NUMBER() OVER (PARTITION BY ...)}，能同时保留最高分那一行的
     * difficulty 与 record_time，不会出现"分数取最高、时间取最低"的错配。
     * 排序与 LIMIT 仍在 SQL 里做。
     */
    public synchronized List<RankEntry> top(String day, int limit) {
        String sql = "SELECT name, score, difficulty, record_time FROM ("
                + "SELECT name, score, difficulty, record_time, "
                + "ROW_NUMBER() OVER (PARTITION BY name ORDER BY score DESC, record_time ASC) AS rn "
                + "FROM daily_rank WHERE day=?) "
                + "WHERE rn=1 ORDER BY score DESC, record_time ASC LIMIT ?";
        List<RankEntry> result = new ArrayList<>();
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, day);
            statement.setInt(2, limit);
            try (ResultSet cursor = statement.executeQuery()) {
                while (cursor.next()) {
                    result.add(new RankEntry(
                            cursor.getString("name"),
                            cursor.getInt("score"),
                            cursor.getInt("difficulty"),
                            cursor.getLong("record_time")));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询日榜失败 day=" + day, e);
        }
        return result;
    }

    public synchronized int count(String day) {
        String sql = "SELECT COUNT(*) FROM daily_rank WHERE day=?";
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, day);
            try (ResultSet cursor = statement.executeQuery()) {
                return cursor.next() ? cursor.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("统计日榜失败 day=" + day, e);
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + path);
    }
}
