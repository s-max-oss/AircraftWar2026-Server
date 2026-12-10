package edu.hitsz.aircraftwar.server.ranking;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/**
 * 云榜 HTTP 服务：JDK 自带 {@link HttpServer}，零第三方依赖。
 *
 * <p>显式用固定线程池而不是默认的单线程执行器：Android 端 {@code enqueue} 是并发的，
 * 两个人同时拉榜时不该排队；4 个线程对演示量级足够。
 */
public final class RankingHttpServer {

    private static final Logger LOG = Logger.getLogger(RankingHttpServer.class.getName());

    private final HttpServer server;
    private final ExecutorService executor;

    public RankingHttpServer(int port, RankingDao dao, DailyRankDao dailyDao) throws IOException {
        server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        RankingHandler handler = new RankingHandler(dao);
        server.createContext("/api/ranks", handler);
        server.createContext("/health", handler);
        // S5 每日挑战：种子对账 + 日榜上传/拉取，走同一个 8080 HTTP，不新增端口。
        DailyRankHandler dailyHandler = new DailyRankHandler(dailyDao);
        server.createContext("/api/daily/ranks", dailyHandler);
        server.createContext("/api/daily/seed", dailyHandler);
        executor = Executors.newFixedThreadPool(4);
        server.setExecutor(executor);
    }

    public void start() {
        server.start();
        LOG.info("[Ranking] http://0.0.0.0:" + server.getAddress().getPort()
                + "  /api/ranks /api/daily/ranks /api/daily/seed /health");
    }

    public void stop() {
        server.stop(0);
        executor.shutdown();
    }
}
