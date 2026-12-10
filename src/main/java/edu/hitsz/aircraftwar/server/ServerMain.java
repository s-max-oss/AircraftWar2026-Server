package edu.hitsz.aircraftwar.server;

import edu.hitsz.aircraftwar.server.battle.BattleRoomManager;
import edu.hitsz.aircraftwar.server.battle.BattleServer;
import edu.hitsz.aircraftwar.server.ranking.DailyRankDao;
import edu.hitsz.aircraftwar.server.ranking.RankingDao;
import edu.hitsz.aircraftwar.server.ranking.RankingHttpServer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 服务端入口：同时起 8888 对战与 8080 云榜。
 *
 * <p>用法：
 * <pre>
 * java -jar AircraftWarServer.jar [battlePort] [httpPort]
 * </pre>
 * 默认 8888 / 8080。SQLite 文件固定写在进程工作目录 {@code ranks.db}。
 */
public final class ServerMain {

    private static final int DEFAULT_BATTLE_PORT = 8888;
    private static final int DEFAULT_HTTP_PORT = 8080;
    /** 单局上限：防止双方都不死导致房间永远不结束。 */
    private static final long BATTLE_TIMEOUT_MS = 10 * 60 * 1000L;

    private ServerMain() {
    }

    public static void main(String[] args) throws Exception {
        int battlePort = intArg(args, 0, DEFAULT_BATTLE_PORT);
        int httpPort = intArg(args, 1, DEFAULT_HTTP_PORT);

        BattleRoomManager roomManager = new BattleRoomManager(BATTLE_TIMEOUT_MS);
        ScheduledExecutorService sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "room-sweeper");
            thread.setDaemon(true);
            return thread;
        });
        sweeper.scheduleAtFixedRate(roomManager::sweep, 10, 10, TimeUnit.SECONDS);

        Thread battleThread = new Thread(new BattleServer(battlePort, roomManager), "battle-accept");
        battleThread.setDaemon(true);
        battleThread.start();

        RankingDao rankingDao = new RankingDao("ranks.db");
        // S5：日榜与总榜共用 ranks.db 文件、各自建表（rank / daily_rank）。
        DailyRankDao dailyRankDao = new DailyRankDao("ranks.db");
        RankingHttpServer rankingServer = new RankingHttpServer(httpPort, rankingDao, dailyRankDao);
        rankingServer.start();

        System.out.println("AircraftWarServer ready: battle=" + battlePort
                + " http=" + httpPort + " ranks=" + rankingDao.count());

        // 主线程挂住；Ctrl+C 结束进程。
        new CountDownLatch(1).await();
    }

    private static int intArg(String[] args, int index, int fallback) {
        if (args == null || args.length <= index) {
            return fallback;
        }
        try {
            return Integer.parseInt(args[index]);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
