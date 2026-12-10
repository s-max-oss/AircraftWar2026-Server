package edu.hitsz.aircraftwar.server.battle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 房间表：建房、加入、快速匹配、超时清扫。
 *
 * <p>用 {@code ConcurrentHashMap} 存房间而不加一把大锁：每个房间内部已经同步，
 * 匹配池只在 {@code join}/{@code cancelWaiting} 里短暂同步，不阻塞已在进行的对局。
 *
 * <p>建房与加入是两条明确的分支（协议 v2）：
 * <pre>
 *  CREATE{difficulty} ──▶ create()：服务端 newRoomId() 生成唯一 6 位房号，房主入房
 *  JOIN{roomId}       ──▶ join()  ：只加入已存在房间；不存在/满员回 ERROR，不再顺手建房
 *  JOIN{""}           ──▶ 快速匹配（协议保留，当前 UI 不展示）
 * </pre>
 */
public final class BattleRoomManager {

    private static final Logger LOG = Logger.getLogger(BattleRoomManager.class.getName());

    private final Map<String, BattleRoom> rooms = new ConcurrentHashMap<>();
    private final List<BattlePeer> waiting = new ArrayList<>();
    private final Random random = new Random();
    private final long timeoutMs;

    public BattleRoomManager(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    /**
     * 建房：服务端生成唯一房间号，房主进房后回 {@code ROOM}。
     *
     * <p>与 {@link #join} 分开的原因：JOIN 只允许"加入已存在的房间"，
     * 房间不存在要报错而不是顺手新建——否则输错房号会悄悄变成自己建房。
     */
    public synchronized BattleRoom create(BattlePeer peer, int difficulty) {
        waiting.remove(peer);
        String roomId = newRoomId();
        BattleRoom room = new BattleRoom(roomId, difficulty, timeoutMs);
        rooms.put(roomId, room);
        room.addPeer(peer);
        LOG.info("[room " + roomId + "] created by " + peer.name() + " difficulty=" + difficulty);
        return room;
    }

    /**
     * 加入房间。
     *
     * @param requestedRoomId 为空表示快速匹配；此时返回 null，连接层只回一个"等待对手"的 ROOM
     * @return 已加入的房间；快速匹配排队中返回 null
     * @throws BattleJoinException 房间不存在/已满/已结束
     */
    public synchronized BattleRoom join(BattlePeer peer, String requestedRoomId, int difficulty) {
        waiting.remove(peer);

        String roomId = requestedRoomId == null ? "" : requestedRoomId.trim();
        if (!roomId.isEmpty()) {
            BattleRoom room = rooms.get(roomId);
            if (room == null) {
                throw new BattleJoinException("ROOM_NOT_FOUND", "房间不存在，请核对房间号");
            }
            BattleRoom.JoinResult result = room.addPeer(peer);
            if (result != BattleRoom.JoinResult.OK) {
                throw new BattleJoinException(result == BattleRoom.JoinResult.FULL
                        ? "ROOM_FULL" : "ROOM_FINISHED",
                        result == BattleRoom.JoinResult.FULL ? "房间已满" : "房间已结束");
            }
            return room;
        }

        BattlePeer opponent = waiting.isEmpty() ? null : waiting.remove(0);
        if (opponent == null) {
            waiting.add(peer);
            LOG.info("[match] " + peer.name() + " waiting for opponent");
            return null;
        }
        String matchedId = newRoomId();
        BattleRoom room = new BattleRoom(matchedId, difficulty, timeoutMs);
        rooms.put(matchedId, room);
        room.addPeer(opponent);
        room.addPeer(peer);
        LOG.info("[match] " + opponent.name() + " vs " + peer.name() + " -> room " + matchedId);
        return room;
    }

    public synchronized void cancelWaiting(BattlePeer peer) {
        waiting.remove(peer);
    }

    /** 连接断开时调用：房间保留给对手收尾，空房间直接删。 */
    public void onPeerClosed(BattleRoom room, BattlePeer peer) {
        if (room == null) {
            return;
        }
        room.onPeerLeft(peer);
        room.removePeer(peer);
        if (room.isEmpty()) {
            rooms.remove(room.roomId(), room);
        }
    }

    /** 由调度器周期调用：超时结算 + 清理已结束的空房间。 */
    public void sweep() {
        long now = System.currentTimeMillis();
        for (BattleRoom room : rooms.values()) {
            room.checkTimeout(now);
        }
        rooms.entrySet().removeIf(entry -> {
            BattleRoom room = entry.getValue();
            return room.isFinished() && room.isEmpty();
        });
    }

    /** 仅供测试与日志：当前房间数。 */
    public int roomCount() {
        return rooms.size();
    }

    private String newRoomId() {
        String id;
        do {
            id = String.format("%06d", random.nextInt(1_000_000));
        } while (rooms.containsKey(id));
        return id;
    }

    /** 加入失败的可读错误码，连接层据此回 {@code ERROR}。 */
    public static final class BattleJoinException extends RuntimeException {
        private final String code;

        public BattleJoinException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
