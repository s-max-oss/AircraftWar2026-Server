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
import java.util.regex.Pattern;

/**
 * 每日挑战 HTTP 路由（S5）。
 *
 * <p>两个 context：
 * <ul>
 *   <li>{@code GET /api/daily/seed?day=yyyy-MM-dd}：返回服务端算出的种子，供客户端对账；</li>
 *   <li>{@code POST /api/daily/ranks}：上传当日成绩 {@code {day,name,score,difficulty}}；</li>
 *   <li>{@code GET /api/daily/ranks?day=&limit=}：拉取该日 Top N。</li>
 * </ul>
 *
 * <p>安全/健壮性口径沿用 {@link RankingHandler}：只做必要的字段与格式校验，
 * 单机演示量级不引入鉴权；异常统一 500，不把栈信息返回给客户端。
 */
public final class DailyRankHandler implements HttpHandler {

    private static final Logger LOG = Logger.getLogger(DailyRankHandler.class.getName());

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;
    /** 日榜键必须是 yyyy-MM-dd；不合法直接 400，避免 SQL 里混进任意字符串。 */
    private static final Pattern DAY_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final DailyRankDao dao;

    public DailyRankHandler(DailyRankDao dao) {
        this.dao = dao;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        try {
            if ("/api/daily/seed".equals(path)) {
                handleSeed(exchange);
                return;
            }
            if (!"/api/daily/ranks".equals(path)) {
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
            LOG.warning("[Daily] " + exchange.getRequestMethod() + " " + path + " failed: " + e);
            reply(exchange, 500, "{\"code\":500,\"message\":\"server error\"}");
        } catch (IOException e) {
            LOG.warning("[Daily] response failed: " + e.getMessage());
        } finally {
            exchange.close();
        }
    }

    private void handleSeed(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            reply(exchange, 405, "{\"code\":405,\"message\":\"method not allowed\"}");
            return;
        }
        String day = queryParam(exchange.getRequestURI(), "day");
        if (day == null || day.isEmpty()) {
            day = DailySeedUtil.todayKey();
        }
        if (!DAY_PATTERN.matcher(day).matches()) {
            reply(exchange, 400, "{\"code\":400,\"message\":\"day must be yyyy-MM-dd\"}");
            return;
        }
        long seed = DailySeedUtil.seedFor(day);
        JsonObject json = new JsonObject();
        json.addProperty("day", day);
        json.addProperty("seed", seed);
        json.addProperty("seedHex", DailySeedUtil.hex(seed));
        json.addProperty("difficulty", DailySeedUtil.CHALLENGE_DIFFICULTY);
        reply(exchange, 200, JsonUtil.gson().toJson(json));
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
        String day = json.has("day") && !json.get("day").isJsonNull()
                ? json.get("day").getAsString().trim() : "";
        String name = json.has("name") && !json.get("name").isJsonNull()
                ? json.get("name").getAsString().trim() : "";
        int score = json.has("score") ? json.get("score").getAsInt() : -1;
        int difficulty = json.has("difficulty") ? json.get("difficulty").getAsInt() : 0;
        if (!DAY_PATTERN.matcher(day).matches() || name.isEmpty() || score < 0) {
            reply(exchange, 400, "{\"code\":400,\"message\":\"day/name/score required\"}");
            return;
        }
        dao.insert(day, new RankEntry(name, score, difficulty, System.currentTimeMillis()));
        reply(exchange, 200, "{\"code\":200}");
    }

    private void handleGet(HttpExchange exchange) throws IOException {
        String day = queryParam(exchange.getRequestURI(), "day");
        if (day == null || day.isEmpty()) {
            day = DailySeedUtil.todayKey();
        }
        if (!DAY_PATTERN.matcher(day).matches()) {
            reply(exchange, 400, "{\"code\":400,\"message\":\"day must be yyyy-MM-dd\"}");
            return;
        }
        int limit = parseLimit(exchange.getRequestURI());
        List<RankEntry> entries = dao.top(day, limit);
        JsonArray array = new JsonArray();
        for (RankEntry entry : entries) {
            JsonObject item = new JsonObject();
            item.addProperty("day", day);
            item.addProperty("name", entry.name());
            item.addProperty("score", entry.score());
            item.addProperty("difficulty", entry.difficulty());
            item.addProperty("recordTime", entry.recordTime());
            array.add(item);
        }
        reply(exchange, 200, JsonUtil.gson().toJson(array));
    }

    private static int parseLimit(URI uri) {
        String value = queryParam(uri, "limit");
        if (value == null) {
            return DEFAULT_LIMIT;
        }
        try {
            return Math.max(1, Math.min(MAX_LIMIT, Integer.parseInt(value)));
        } catch (NumberFormatException ignored) {
            return DEFAULT_LIMIT;
        }
    }

    private static String queryParam(URI uri, String key) {
        String query = uri.getQuery();
        if (query == null) {
            return null;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (key.equals(pair.substring(0, eq))) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
