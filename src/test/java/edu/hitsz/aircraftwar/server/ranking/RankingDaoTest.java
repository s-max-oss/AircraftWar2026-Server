package edu.hitsz.aircraftwar.server.ranking;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 云榜 DAO 单测：用临时 SQLite 文件，验证入库、排序与 limit。
 */
public class RankingDaoTest {

    @Test
    public void insertAndTopOrder() throws Exception {
        Path db = Files.createTempFile("ranks-test", ".db");
        Files.deleteIfExists(db);
        try {
            RankingDao dao = new RankingDao(db.toString());
            dao.insert(new RankEntry("甲", 100, 2, 1L));
            dao.insert(new RankEntry("乙", 300, 1, 2L));
            dao.insert(new RankEntry("丙", 100, 3, 0L));

            List<RankEntry> top = dao.top(2);
            assertEquals(2, top.size());
            assertEquals("乙", top.get(0).name());
            // 同分 100：record_time 小的（丙）排前面
            assertEquals("丙", top.get(1).name());
            assertEquals(3, dao.count());
        } finally {
            Files.deleteIfExists(db);
        }
    }

    @Test
    public void emptyRankingReturnsEmptyList() throws Exception {
        Path db = Files.createTempFile("ranks-empty", ".db");
        Files.deleteIfExists(db);
        try {
            RankingDao dao = new RankingDao(db.toString());
            assertTrue(dao.top(20).isEmpty());
            assertEquals(0, dao.count());
        } finally {
            Files.deleteIfExists(db);
        }
    }
}
