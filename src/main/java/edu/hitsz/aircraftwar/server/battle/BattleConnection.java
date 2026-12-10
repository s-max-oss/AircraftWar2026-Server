package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonObject;
import edu.hitsz.aircraftwar.server.util.JsonUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 一条客户端连接：一个读线程，一行一条 JSON。
 *
 * <p>分帧方式照课件：{@code PrintWriter.println} 自动补换行、{@code readLine} 按换行切；
 * 一行一条完整 JSON，所以消息里不能有裸换行（Gson 序列化时已转义）。
 *
 * <p>消息数据流（一条连接内）：
 * <pre>
 *  Socket 输入 ──readLine──▶ JsonObject ──type 分派──▶ HELLO：记 playerId/name
 *                                                    CREATE/JOIN：交给 BattleRoomManager
 *                                                    STATE/DEAD：交给当前 BattleRoom
 *  BattlePeer.send ──▶ PrintWriter.println（UTF-8）──▶ Socket 输出
 *  连接断开 ──finally──▶ manager.onPeerClosed（房间判负/清理）
 * </pre>
 */
public final class BattleConnection implements Runnable, BattlePeer {

    private static final Logger LOG = Logger.getLogger(BattleConnection.class.getName());

    private final Socket socket;
    private final BattleRoomManager manager;
    private final PrintWriter writer;

    private volatile String playerId = "";
    private volatile String name = "";
    private volatile BattleRoom room;

    public BattleConnection(Socket socket, BattleRoomManager manager) throws IOException {
        this.socket = socket;
        this.manager = manager;
        this.writer = new PrintWriter(
                socket.getOutputStream(), true, StandardCharsets.UTF_8);
    }

    @Override
    public String playerId() {
        return playerId;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void send(JsonObject message) {
        synchronized (writer) {
            writer.println(JsonUtil.toLine(message));
        }
    }

    @Override
    public void run() {
        LOG.info("[conn] accept " + socket.getRemoteSocketAddress());
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonObject message;
                try {
                    message = JsonUtil.parse(line);
                } catch (RuntimeException e) {
                    send(BattleMessageCodec.error("BAD_JSON", "报文不是合法 JSON"));
                    continue;
                }
                if (!handle(message)) {
                    break;
                }
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "[conn] " + playerId + " closed: " + e.getMessage());
        } finally {
            cleanup();
        }
    }

    /** @return false 表示主动要求断开（LEAVE） */
    private boolean handle(JsonObject message) {
        String type = BattleMessageCodec.typeOf(message);
        switch (type) {
            case BattleMessageCodec.HELLO:
                playerId = stringField(message, "playerId");
                name = stringField(message, "name");
                JsonObject welcome = BattleMessageCodec.create(BattleMessageCodec.WELCOME);
                welcome.addProperty("playerId", playerId);
                welcome.addProperty("serverTime", System.currentTimeMillis());
                send(welcome);
                LOG.info("[conn] HELLO " + name + " (" + playerId + ")");
                return true;
            case BattleMessageCodec.CREATE: {
                if (playerId.isEmpty()) {
                    send(BattleMessageCodec.error("NO_HELLO", "先发 HELLO"));
                    return true;
                }
                int createDifficulty = message.has("difficulty")
                        ? message.get("difficulty").getAsInt() : 2;
                room = manager.create(this, createDifficulty);
                return true;
            }
            case BattleMessageCodec.JOIN:
                handleJoin(message);
                return true;
            case BattleMessageCodec.STATE: {
                BattleRoom stateRoom = requestRoom();
                if (stateRoom != null) {
                    stateRoom.onState(this, message);
                }
                return true;
            }
            case BattleMessageCodec.DEAD: {
                BattleRoom deadRoom = requestRoom();
                if (deadRoom != null) {
                    // 最终成绩以 DEAD 为准；老客户端不带字段时用 -1 表示"沿用最后一次 STATE"。
                    deadRoom.onDead(this, intField(message, "score", -1),
                            intField(message, "kills", -1));
                }
                return true;
            }
            case BattleMessageCodec.LEAVE:
                return false;
            case BattleMessageCodec.PING:
                JsonObject pong = BattleMessageCodec.create(BattleMessageCodec.PONG);
                pong.addProperty("t", message.has("t") ? message.get("t").getAsLong() : 0L);
                send(pong);
                return true;
            default:
                send(BattleMessageCodec.error("BAD_TYPE", "未知消息类型: " + type));
                return true;
        }
    }

    private void handleJoin(JsonObject message) {
        if (playerId.isEmpty()) {
            send(BattleMessageCodec.error("NO_HELLO", "先发 HELLO"));
            return;
        }
        String roomId = stringField(message, "roomId");
        int difficulty = message.has("difficulty") ? message.get("difficulty").getAsInt() : 2;
        try {
            BattleRoom joined = manager.join(this, roomId, difficulty);
            room = joined;
            if (joined == null) {
                // 快速匹配排队中：先回一条 WAITING，等第二个人到齐由房间广播 START。
                JsonObject waiting = BattleMessageCodec.create(BattleMessageCodec.ROOM);
                waiting.addProperty("status", "MATCHING");
                send(waiting);
            }
        } catch (BattleRoomManager.BattleJoinException e) {
            send(BattleMessageCodec.error(e.code(), e.getMessage()));
        }
    }

    private BattleRoom requestRoom() {
        BattleRoom current = room;
        if (current == null) {
            send(BattleMessageCodec.error("NO_ROOM", "尚未加入房间"));
        }
        return current;
    }

    private void cleanup() {
        BattleRoom current = room;
        manager.onPeerClosed(current, this);
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败没有可补救的动作
        }
        LOG.info("[conn] closed " + name + " (" + playerId + ")");
    }

    private static String stringField(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString() : "";
    }

    private static int intField(JsonObject object, String key, int fallback) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsInt() : fallback;
    }
}
