package edu.hitsz.aircraftwar.server.ranking;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;

/**
 * 每日挑战种子（服务端实现）。
 *
 * <p><b>必须与客户端 {@code core/logic/DailySeed} 逐字节一致</b>：同样的盐、同样的 FNV-1a 64
 * 位算法、同样的 UTF-8 字节序。两端各自写一个固定向量单测（{@code 2026-12-10} 的期望值写死），
 * 等价于把"种子协议"固化下来；只改一端会立刻测试失败。
 *
 * <p>服务端也提供 {@code GET /api/daily/seed}，验收时用它和客户端页面上的种子对照，
 * 证明"当日种子全员一致"不是本地自说自话。
 */
public final class DailySeedUtil {

    /** 日切分时区（北京时间）；客户端手册与验收都按它。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 种子版本盐，与客户端 {@code DailySeed.SEED_SALT} 完全一致。 */
    public static final String SEED_SALT = "AircraftWar2026-daily:v1:";

    /** 每日挑战固定难度：普通（2），与客户端 {@code DailySeed.CHALLENGE_DIFFICULTY} 一致。 */
    public static final int CHALLENGE_DIFFICULTY = 2;

    private DailySeedUtil() {
    }

    public static String dayKey(long epochMillis) {
        // 与客户端同写法（Java 8 基线）；服务端 JDK 17 两种都支持，但保持一行对一行便于对照。
        return Instant.ofEpochMilli(epochMillis).atZone(ZONE).toLocalDate().toString();
    }

    public static String todayKey() {
        return dayKey(System.currentTimeMillis());
    }

    public static long seedFor(String dayKey) {
        return fnv1a64(SEED_SALT + dayKey);
    }

    public static String hex(long seed) {
        return Long.toHexString(seed);
    }

    /** 与客户端 {@code DailySeed.fnv1a64} 同规格；UTF-8 字节、64 位回绕。 */
    static long fnv1a64(String text) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xffL);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
