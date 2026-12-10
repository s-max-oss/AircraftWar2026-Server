package edu.hitsz.aircraftwar.server.ranking;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import edu.hitsz.aircraftwar.server.util.JsonUtil;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Logger;

/**
 * 云榜路由：POST 入库、GET 按分降序、GET /health 探活。
 *
 * <p>一条 handler 同时挂在 {@code /api/ranks} 与 {@code /health} 上，
 * 按请求方法和路径分流；这是课件 p18 "共用一个路由" 的写法。
 *
 * <p>云榜数据流（与对战 Socket 完全独立，走 8080 HTTP）：
 * <pre>
 *  客户端结算页 ──POST /api/ranks {name,score,difficulty}──▶ 校验 ──▶ RankingDao.insert ──▶ SQLite
 *  排行榜页    ──GET  /api/ranks?limit=N──▶ RankingDao.top(N) ──▶ JSON 数组 ──▶ 客户端解析展示
 * </pre>
 * 排序与 LIMIT 都在 SQL 层完成，客户端不重排；本地 SQLite 仍是客户端真相源，
 * 云榜只是"能看全网"的附加能力，失败不影响结算。
 */
public final class RankingHandler implements HttpHandler {

    private static final Logger LOG = Logger.getLogger(RankingHandler.class.getName());

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final RankingDao dao;

    public RankingHandler(RankingDao dao) {
        this.dao = dao;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        try {
            if ("/health".equals(path)) {
                reply(exchange, 200, "{\"status\":\"ok\"}");
                return;
            }
            if (!"/api/ranks".equals(path)) {
                reply(exchange, 404, "{\"code\":404,\"message\":\"not found\"}");
                return;
            }
            String method = exchange.getRequestMethod();
            if ("POST".equalsIgnoreCase(method)) {
                handlePost(exchange);
            } else if ("GET".equalsIgnoreCase(method)) {
                handleGet(exchange);
            } else {
                reply(exchange, 405, "{\"code\":405,\"message\":\"method not allowed\"}");
            }
        } catch (RuntimeException e) {
            LOG.warning("[Ranking] " + methodOf(exchange) + " " + path + " failed: " + e);
            reply(exchange, 500, "{\"code\":500,\"message\":\"server error\"}");
        } catch (IOException e) {
            LOG.warning("[Ranking] response failed: " + e.getMessage());
        } finally {
            exchange.close();
        }
    }

    private void handlePost(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonObject json;
        try {
            json = JsonParser.parseString(body).getAsJsonObject();
        } catch (RuntimeException e) {
            reply(exchange, 400, "{\"code\":400,\"message\":\"invalid json\"}");
            return;
        }
        String name = json.has("name") && !json.get("name").isJsonNull()
                ? json.get("name").getAsString().trim() : "";
        int score = json.has("score") ? json.get("score").getAsInt() : -1;
        int difficulty = json.has("difficulty") ? json.get("difficulty").getAsInt() : 0;
        if (name.isEmpty() || score < 0) {
            reply(exchange, 400, "{\"code\":400,\"message\":\"name/score required\"}");
            return;
        }
        dao.insert(new RankEntry(name, score, difficulty, System.currentTimeMillis()));
        reply(exchange, 200, "{\"code\":200}");
    }

    private void handleGet(HttpExchange exchange) throws IOException {
        int limit = parseLimit(exchange.getRequestURI());
        List<RankEntry> entries = dao.top(limit);
        JsonArray array = new JsonArray();
        for (RankEntry entry : entries) {
            JsonObject item = new JsonObject();
            item.addProperty("name", entry.name());
            item.addProperty("score", entry.score());
            item.addProperty("difficulty", entry.difficulty());
            item.addProperty("recordTime", entry.recordTime());
            array.add(item);
        }
        reply(exchange, 200, JsonUtil.gson().toJson(array));
    }

    private static int parseLimit(URI uri) {
        String query = uri.getQuery();
        if (query == null) {
            return DEFAULT_LIMIT;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0 || !"limit".equals(pair.substring(0, eq))) {
                continue;
            }
            try {
                int value = Integer.parseInt(pair.substring(eq + 1));
                return Math.max(1, Math.min(MAX_LIMIT, value));
            } catch (NumberFormatException ignored) {
                return DEFAULT_LIMIT;
            }
        }
        return DEFAULT_LIMIT;
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        // 单机联调/浏览器直接打开时不至于被 CORS 挡；演示期用明文 HTTP，正式产品应上 HTTPS。
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String methodOf(HttpExchange exchange) {
        return exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
    }
}
