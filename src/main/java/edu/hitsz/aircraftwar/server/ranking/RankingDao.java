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
 * 云榜的 SQLite 访问对象。
 *
 * <p>为什么每次操作新开连接：SQLite 是文件级锁，连接池在这个量级（单机演示）没有收益；
 * 用 synchronized 串行化写入，避免并发写把库锁住。
 *
 * <p>排序与 LIMIT 放在 SQL 里（课件原话"别让手机全表排序"）。
 *
 * <p>数据流：HTTP handler ──▶ insert/top ──▶ JDBC ──▶ 仓库根目录的 ranks.db。
 * 题库与云榜互不影响：这个库只存 rank 表，客户端本地 SQLite 才是玩家记录的真相源。
 */
public final class RankingDao {

    private static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS rank ("
            + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "name TEXT NOT NULL,"
            + "score INTEGER NOT NULL,"
            + "difficulty INTEGER NOT NULL DEFAULT 0,"
            + "record_time INTEGER NOT NULL)";

    private final String path;

    public RankingDao(String path) {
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
        } catch (SQLException e) {
            throw new IllegalStateException("初始化 rank 表失败: " + path, e);
        }
    }

    public synchronized void insert(RankEntry entry) {
        String sql = "INSERT INTO rank(name, score, difficulty, record_time) VALUES(?,?,?,?)";
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entry.name());
            statement.setInt(2, entry.score());
            statement.setInt(3, entry.difficulty());
            statement.setLong(4, entry.recordTime());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("写入云榜失败", e);
        }
    }

    public synchronized List<RankEntry> top(int limit) {
        String sql = "SELECT name, score, difficulty, record_time FROM rank "
                + "ORDER BY score DESC, record_time ASC LIMIT ?";
        List<RankEntry> result = new ArrayList<>();
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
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
            throw new IllegalStateException("查询云榜失败", e);
        }
        return result;
    }

    public synchronized int count() {
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet cursor = statement.executeQuery("SELECT COUNT(*) FROM rank")) {
            return cursor.next() ? cursor.getInt(1) : 0;
        } catch (SQLException e) {
            throw new IllegalStateException("统计云榜失败", e);
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + path);
    }
}
