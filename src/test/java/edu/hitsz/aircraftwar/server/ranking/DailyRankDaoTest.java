package edu.hitsz.aircraftwar.server.ranking;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 日榜 DAO 单测（S5）：验证按日切分、排序、limit。
 *
 * <p>关键用例是 {@code daysAreIsolated}：同一个人分两天上榜，任何一天的查询都只能看到
 * 当天记录——这就是 DoD"日榜按日切分"的服务端证据。
 */
public class DailyRankDaoTest {

    @Test
    public void insertAndTopOrder() throws Exception {
        Path db = Files.createTempFile("daily-ranks-test", ".db");
        Files.deleteIfExists(db);
        try {
            DailyRankDao dao = new DailyRankDao(db.toString());
            dao.insert("2026-12-10", new RankEntry("甲", 100, 2, 1L));
            dao.insert("2026-12-10", new RankEntry("乙", 300, 2, 2L));
            dao.insert("2026-12-10", new RankEntry("丙", 100, 2, 0L));

            List<RankEntry> top = dao.top("2026-12-10", 2);
            assertEquals(2, top.size());
            assertEquals("乙", top.get(0).name());
            // 同分 100：record_time 小的（丙）排前面
            assertEquals("丙", top.get(1).name());
            assertEquals(3, dao.count("2026-12-10"));
        } finally {
            Files.deleteIfExists(db);
        }
    }

    @Test
    public void daysAreIsolated() throws Exception {
        Path db = Files.createTempFile("daily-ranks-days", ".db");
        Files.deleteIfExists(db);
        try {
            DailyRankDao dao = new DailyRankDao(db.toString());
            dao.insert("2026-12-09", new RankEntry("昨天", 900, 2, 1L));
            dao.insert("2026-12-10", new RankEntry("今天", 10, 2, 2L));

            assertEquals(1, dao.count("2026-12-09"));
            assertEquals(1, dao.count("2026-12-10"));
            assertEquals(0, dao.count("2026-12-11"));

            assertEquals("昨天", dao.top("2026-12-09", 20).get(0).name());
            assertEquals("今天", dao.top("2026-12-10", 20).get(0).name());
            assertTrue(dao.top("2026-12-11", 20).isEmpty());
        } finally {
            Files.deleteIfExists(db);
        }
    }

    @Test
    public void samePlayerOnlyKeepsBestEntryPerDay() throws Exception {
        Path db = Files.createTempFile("daily-ranks-best", ".db");
        Files.deleteIfExists(db);
        try {
            DailyRankDao dao = new DailyRankDao(db.toString());
            dao.insert("2026-12-10", new RankEntry("甲", 100, 2, 1L));
            dao.insert("2026-12-10", new RankEntry("甲", 300, 2, 5L));
            dao.insert("2026-12-10", new RankEntry("甲", 200, 2, 9L));
            dao.insert("2026-12-10", new RankEntry("乙", 300, 2, 2L));
            dao.insert("2026-12-10", new RankEntry("丙", 50, 2, 3L));

            List<RankEntry> top = dao.top("2026-12-10", 20);
            // 三个玩家各一条；甲只保留 300（最高），不是三条记录。
            assertEquals(3, top.size());
            assertEquals("乙", top.get(0).name()); // 与甲同分，乙的 record_time 更早
            assertEquals(300, top.get(0).score());
            assertEquals("甲", top.get(1).name());
            assertEquals(300, top.get(1).score());
            assertEquals("丙", top.get(2).name());
            assertEquals(5, dao.count("2026-12-10")); // 原始记录仍然 5 条
        } finally {
            Files.deleteIfExists(db);
        }
    }

    @Test
    public void emptyDayReturnsEmptyList() throws Exception {
        Path db = Files.createTempFile("daily-ranks-empty", ".db");
        Files.deleteIfExists(db);
        try {
            DailyRankDao dao = new DailyRankDao(db.toString());
            assertTrue(dao.top("2026-12-10", 20).isEmpty());
            assertEquals(0, dao.count("2026-12-10"));
        } finally {
            Files.deleteIfExists(db);
        }
    }
}
