package edu.hitsz.aircraftwar.server.ranking;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 种子一致性测试（服务端，S5）。
 *
 * <p>固定向量必须与客户端 {@code DailySeedTest} 完全相同——
 * {@code 2026-12-10 → 5498518752669403642L}。两端独立实现、独立测试、同一个数字，
 * 这叫"协议级一致"；只改一端，CI 立刻红。
 */
public class DailySeedUtilTest {

    @Test
    public void seedVectorMatchesClient() {
        assertEquals(5498518752669403642L, DailySeedUtil.seedFor("2026-12-10"));
        assertEquals(5498519852181031853L, DailySeedUtil.seedFor("2026-12-11"));
        assertEquals(5499483024367155464L, DailySeedUtil.seedFor("2026-12-09"));
        assertEquals("4c4ea9ac53af09fa", DailySeedUtil.hex(5498518752669403642L));
    }

    @Test
    public void dayKeyUsesBeijingTimeAcrossMidnight() {
        long beforeMidnight = LocalDate.of(2026, 12, 10).atTime(LocalTime.of(23, 59, 59))
                .atZone(DailySeedUtil.ZONE).toInstant().toEpochMilli();
        assertEquals("2026-12-10", DailySeedUtil.dayKey(beforeMidnight));

        long beijingMidnight = LocalDate.of(2026, 12, 11).atStartOfDay(DailySeedUtil.ZONE)
                .toInstant().toEpochMilli();
        assertEquals("2026-12-11", DailySeedUtil.dayKey(beijingMidnight));
        assertEquals("2026-12-10", DailySeedUtil.dayKey(beijingMidnight - 1));
    }

    @Test
    public void differentDaysDiffer() {
        assertNotEquals(DailySeedUtil.seedFor("2026-12-10"), DailySeedUtil.seedFor("2026-12-11"));
        assertEquals(2, DailySeedUtil.CHALLENGE_DIFFICULTY);
        assertTrue(DailySeedUtil.todayKey().matches("\\d{4}-\\d{2}-\\d{2}"));
    }
}
