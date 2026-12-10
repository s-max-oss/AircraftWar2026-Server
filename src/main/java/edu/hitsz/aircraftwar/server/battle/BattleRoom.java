package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import edu.hitsz.aircraftwar.server.util.JsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

/**
 * 一个双人对战房间：配对、转发分数、双方都死亡后裁决。
 *
 * <p>规则依据 {@code 实验5_V3.pdf} p4：任一方的分数变化要实时让另一方看到；
 * <b>两方都死亡</b>才结束并同步展示最终分数。因此一方死亡时房间不结束，只转发
 * {@code PEER_DEAD}，等另一方也死亡（或超时）再广播 {@code OVER}。
 *
 * <p>线程模型：每个客户端一个读线程，会并发调用本类；所有状态变更方法都加
 * {@code synchronized}，房间内不做阻塞 IO（send 由连接层自己加锁）。
 *
 * <p>数据流（服务端视角，只转发与裁决，不模拟玩家）：
 * <pre>
 *  客户端 STATE ──▶ onState ──▶ 原样包成 OPPONENT 给对手（10 Hz 直转，不合并）
 *  客户端 DEAD  ──▶ onDead  ──▶ 记录该玩家；先死回 PEER_DEAD 给另一方，
 *                              两人都死才广播 OVER{winnerId,players[]}
 *  连接断开     ──▶ onPeerLeft ──▶ 剩下的人收 PEER_LEFT，按当前分数结算
 *  超时         ──▶ checkTimeout ──▶ 按当前分数结算（10 分钟兜底）
 * </pre>
 */
public final class BattleRoom {

    private static final Logger LOG = Logger.getLogger(BattleRoom.class.getName());

    /** 加入结果：房间已满或已结束时要能回错误，而不是静默失败。 */
    public enum JoinResult {
        OK, FULL, FINISHED
    }

    private final String roomId;
    private final int difficulty;
    private final long timeoutMs;
    /**
     * 对局种子（S5 增强）：房间创建时生成一次，随 {@code START} 下发。
     *
     * <p>两端用同一个 seed 构造 {@code Random}，敌人出生与掉落序列完全一致，
     * 即"双方打同一关"。旧客户端忽略该字段，不影响协议向下兼容。
     */
    private final long seed = ThreadLocalRandom.current().nextLong();
    private final List<BattlePeer> peers = new ArrayList<>();
    private final Map<String, PlayerSlot> slots = new LinkedHashMap<>();

    private boolean running;
    private boolean finished;
    private long startAtMillis;

    public BattleRoom(String roomId, int difficulty, long timeoutMs) {
        this.roomId = roomId;
        this.difficulty = difficulty;
        this.timeoutMs = timeoutMs;
    }

    public synchronized String roomId() {
        return roomId;
    }

    public synchronized int playerCount() {
        return peers.size();
    }

    public synchronized boolean isFinished() {
        return finished;
    }

    public synchronized boolean isEmpty() {
        return peers.isEmpty();
    }

    /**
     * 加入房间。第二个人进来时立即开局并广播 {@code START}。
     */
    public synchronized JoinResult addPeer(BattlePeer peer) {
        if (finished) {
            return JoinResult.FINISHED;
        }
        if (peers.size() >= 2) {
            return JoinResult.FULL;
        }
        peers.add(peer);
        slots.put(peer.playerId(), new PlayerSlot(peer.playerId(), peer.name()));

        LOG.info("[room " + roomId + "] join " + peer.name() + " (" + peer.playerId()
                + "), " + peers.size() + "/2");
        broadcastRoom();
        if (peers.size() == 2) {
            start();
        }
        return JoinResult.OK;
    }

    /** 双方到齐：记录开局时间并广播 {@code START}。 */
    private void start() {
        if (running) {
            return;
        }
        running = true;
        startAtMillis = System.currentTimeMillis();
        JsonObject start = BattleMessageCodec.create(BattleMessageCodec.START);
        start.addProperty("roomId", roomId);
        start.addProperty("difficulty", difficulty);
        start.addProperty("seed", seed);
        JsonArray players = new JsonArray();
        for (PlayerSlot slot : slots.values()) {
            players.add(playerJson(slot));
        }
        start.add("players", players);
        broadcast(start);
        LOG.info("[room " + roomId + "] START difficulty=" + difficulty + " seed=" + seed);
    }

    /**
     * 收到一方分数：更新房间内的记录，并把对手视角转发给另一方。
     *
     * <p>服务端不改分数、不算杀敌，只做"记分板 + 转发"；分数以客户端上报为准，
     * 这是 V3 允许的口径（不做反作弊），答辩时要说明这个边界。
     */
    public synchronized void onState(BattlePeer from, JsonObject state) {
        if (!running || finished) {
            return;
        }
        PlayerSlot slot = slots.get(from.playerId());
        if (slot == null) {
            return;
        }
        slot.score = intField(state, "score", slot.score);
        slot.hp = intField(state, "hp", slot.hp);
        slot.kills = intField(state, "kills", slot.kills);
        slot.alive = boolField(state, "alive", slot.alive);

        JsonObject opponent = BattleMessageCodec.create(BattleMessageCodec.OPPONENT);
        opponent.addProperty("playerId", slot.playerId);
        opponent.addProperty("score", slot.score);
        opponent.addProperty("hp", slot.hp);
        opponent.addProperty("kills", slot.kills);
        opponent.addProperty("alive", slot.alive);
        sendToOthers(from, opponent);
    }

    /**
     * 一方死亡：房间保持，通知另一方"对手已阵亡"；
     * 若这也是最后一名存活者，则立即结算。
     *
     * <p>旧重载保留给不带成绩的 DEAD（兼容老客户端）；新协议从 DEAD 里取最终分，
     * 避免把最多 100ms 前的 STATE 当最终成绩。
     */
    public synchronized void onDead(BattlePeer from) {
        onDead(from, -1, -1);
    }

    /**
     * 一方死亡，并携带最终 score/kills。
     *
     * @param finalScore 最终分数；负数表示消息没带，沿用最后一次 STATE
     * @param finalKills 最终击杀；负数表示消息没带，沿用最后一次 STATE
     */
    public synchronized void onDead(BattlePeer from, int finalScore, int finalKills) {
        if (!running || finished) {
            return;
        }
        PlayerSlot slot = slots.get(from.playerId());
        if (slot == null || !slot.alive) {
            return;
        }
        if (finalScore >= 0) {
            slot.score = finalScore;
        }
        if (finalKills >= 0) {
            slot.kills = finalKills;
        }
        slot.alive = false;
        slot.survivedMs = elapsedMillis();
        LOG.info("[room " + roomId + "] dead " + slot.name + " score=" + slot.score
                + " survived=" + slot.survivedMs + "ms");

        JsonObject peerDead = BattleMessageCodec.create(BattleMessageCodec.PEER_DEAD);
        peerDead.addProperty("playerId", slot.playerId);
        peerDead.addProperty("name", slot.name);
        peerDead.addProperty("score", slot.score);
        peerDead.addProperty("kills", slot.kills);
        peerDead.addProperty("survivedMs", slot.survivedMs);
        sendToOthers(from, peerDead);

        checkFinish();
    }

    /** 对手掉线：本方按当前分数结束本局，结果里标注对方离线。 */
    public synchronized void onPeerLeft(BattlePeer left) {
        if (finished) {
            return;
        }
        PlayerSlot slot = slots.get(left.playerId());
        if (slot != null) {
            slot.alive = false;
            slot.survivedMs = elapsedMillis();
            slot.offline = true;
        }
        JsonObject peerLeft = BattleMessageCodec.create(BattleMessageCodec.PEER_LEFT);
        peerLeft.addProperty("playerId", left.playerId());
        peerLeft.addProperty("reason", "disconnected");
        sendToOthers(left, peerLeft);

        if (running) {
            // 一方掉线、另一方还在打：不无限等，按当前分数结算，结果里标注对手离线。
            LOG.info("[room " + roomId + "] peer left, settle by current score");
            finish();
        }
    }

    /** 超时兜底：防止双方都不死导致房间永远不结束。 */
    public synchronized void checkTimeout(long now) {
        if (running && !finished && now - startAtMillis >= timeoutMs) {
            LOG.info("[room " + roomId + "] timeout, settle by current score");
            for (PlayerSlot slot : slots.values()) {
                if (slot.alive) {
                    slot.survivedMs = elapsedMillis();
                }
            }
            finish();
        }
    }

    public synchronized void removePeer(BattlePeer peer) {
        peers.remove(peer);
    }

    // ==================== 结算 ====================

    private void checkFinish() {
        for (PlayerSlot slot : slots.values()) {
            if (slot.alive) {
                return;
            }
        }
        finish();
    }

    private void finish() {
        if (finished) {
            return;
        }
        finished = true;
        running = false;

        String winnerId = decideWinner();
        JsonObject over = BattleMessageCodec.create(BattleMessageCodec.OVER);
        over.addProperty("roomId", roomId);
        if (winnerId == null) {
            over.add("winnerId", JsonNull.INSTANCE);
        } else {
            over.addProperty("winnerId", winnerId);
        }
        JsonArray players = new JsonArray();
        for (PlayerSlot slot : slots.values()) {
            JsonObject p = playerJson(slot);
            p.addProperty("score", slot.score);
            p.addProperty("kills", slot.kills);
            p.addProperty("alive", slot.alive);
            p.addProperty("survivedMs", slot.survivedMs);
            p.addProperty("offline", slot.offline);
            players.add(p);
        }
        over.add("players", players);
        broadcast(over);
        LOG.info("[room " + roomId + "] OVER winner=" + winnerId);
    }

    /**
     * 裁决：有人掉线时，掉线方判负（弃权），另一方直接胜；
     * 双方都在线（双死/超时）时，分数高者胜、同分比存活时间、再同则平局。
     * 不按"谁后死"判负——先死但分高仍然是赢家，否则玩家会故意拖时间。
     */
    private String decideWinner() {
        PlayerSlot online = null;
        int onlineCount = 0;
        for (PlayerSlot slot : slots.values()) {
            if (!slot.offline) {
                online = slot;
                onlineCount++;
            }
        }
        if (onlineCount == 1) {
            return online.playerId;
        }
        if (onlineCount == 0) {
            return null;
        }

        PlayerSlot best = null;
        boolean tie = false;
        for (PlayerSlot slot : slots.values()) {
            if (best == null) {
                best = slot;
                continue;
            }
            int cmp = compare(slot, best);
            if (cmp > 0) {
                best = slot;
                tie = false;
            } else if (cmp == 0) {
                tie = true;
            }
        }
        if (tie || best == null) {
            return null;
        }
        return best.playerId;
    }

    private static int compare(PlayerSlot a, PlayerSlot b) {
        if (a.score != b.score) {
            return Integer.compare(a.score, b.score);
        }
        return Long.compare(a.survivedMs, b.survivedMs);
    }

    // ==================== 消息与工具 ====================

    private void broadcastRoom() {
        JsonObject room = BattleMessageCodec.create(BattleMessageCodec.ROOM);
        room.addProperty("roomId", roomId);
        room.addProperty("difficulty", difficulty);
        room.addProperty("status", running ? "RUNNING" : "WAITING");
        JsonArray players = new JsonArray();
        for (PlayerSlot slot : slots.values()) {
            players.add(playerJson(slot));
        }
        room.add("players", players);
        broadcast(room);
    }

    private static JsonObject playerJson(PlayerSlot slot) {
        JsonObject p = new JsonObject();
        p.addProperty("playerId", slot.playerId);
        p.addProperty("name", slot.name);
        return p;
    }

    private void broadcast(JsonObject message) {
        for (BattlePeer peer : peers) {
            sendQuietly(peer, message);
        }
    }

    private void sendToOthers(BattlePeer from, JsonObject message) {
        for (BattlePeer peer : peers) {
            if (!peer.playerId().equals(from.playerId())) {
                sendQuietly(peer, message);
            }
        }
    }

    private static void sendQuietly(BattlePeer peer, JsonObject message) {
        try {
            peer.send(message);
        } catch (RuntimeException e) {
            // 对端已经断开：不能因为发送失败拖垮房间里的另一个玩家。
            LOG.warning("send failed to " + peer.playerId() + ": " + e.getMessage());
        }
    }

    private long elapsedMillis() {
        return startAtMillis <= 0 ? 0 : Math.max(0, System.currentTimeMillis() - startAtMillis);
    }

    private static int intField(JsonObject object, String key, int fallback) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsInt() : fallback;
    }

    private static boolean boolField(JsonObject object, String key, boolean fallback) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsBoolean() : fallback;
    }

    /** 房间内每个玩家的记分板与生死状态。 */
    private static final class PlayerSlot {
        final String playerId;
        final String name;
        int score;
        int kills;
        int hp;
        boolean alive = true;
        boolean offline;
        long survivedMs;

        PlayerSlot(String playerId, String name) {
            this.playerId = playerId;
            this.name = name;
        }
    }
}
