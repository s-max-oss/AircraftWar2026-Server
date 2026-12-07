package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 建房/加入语义单测（协议 v2）。
 *
 * <p>关键规则：CREATE 才建房；JOIN 只加入已存在的房间，不存在必须报错，
 * 不能"输错房号顺手建房"。
 */
public class BattleRoomManagerTest {

    private static final long TIMEOUT = 10 * 60 * 1000L;

    @Test
    public void createRoomReturnsSixDigitIdAndWaits() {
        BattleRoomManager manager = new BattleRoomManager(TIMEOUT);
        FakePeer host = new FakePeer("p1", "房主");

        BattleRoom room = manager.create(host, 3);

        assertNotNull(room);
        assertEquals(6, room.roomId().length());
        assertEquals(1, room.playerCount());
        assertEquals(1, manager.roomCount());
        assertTrue(host.has(BattleMessageCodec.ROOM));
        assertEquals("WAITING", host.last(BattleMessageCodec.ROOM).get("status").getAsString());
    }

    @Test
    public void joinMissingRoomFails() {
        BattleRoomManager manager = new BattleRoomManager(TIMEOUT);
        FakePeer guest = new FakePeer("p2", "玩家2");

        try {
            manager.join(guest, "999999", 2);
            fail("join missing room should fail");
        } catch (BattleRoomManager.BattleJoinException e) {
            assertEquals("ROOM_NOT_FOUND", e.code());
        }
    }

    @Test
    public void createThenJoinStartsBattle() {
        BattleRoomManager manager = new BattleRoomManager(TIMEOUT);
        FakePeer host = new FakePeer("p1", "房主");
        FakePeer guest = new FakePeer("p2", "玩家2");

        BattleRoom room = manager.create(host, 3);
        BattleRoom joined = manager.join(guest, room.roomId(), 1);

        assertEquals(room.roomId(), joined.roomId());
        assertEquals(2, room.playerCount());
        assertTrue(host.has(BattleMessageCodec.START));
        assertTrue(guest.has(BattleMessageCodec.START));
        // 难度以房主为准：房主选 3（困难），加入者带的 1 被忽略
        assertEquals(3, guest.last(BattleMessageCodec.START).get("difficulty").getAsInt());
    }

    @Test
    public void joinFullRoomFails() {
        BattleRoomManager manager = new BattleRoomManager(TIMEOUT);
        FakePeer host = new FakePeer("p1", "房主");
        FakePeer guest = new FakePeer("p2", "玩家2");
        BattleRoom room = manager.create(host, 2);
        manager.join(guest, room.roomId(), 2);

        FakePeer third = new FakePeer("p3", "玩家3");
        try {
            manager.join(third, room.roomId(), 2);
            fail("join full room should fail");
        } catch (BattleRoomManager.BattleJoinException e) {
            assertEquals("ROOM_FULL", e.code());
        }
    }

    private static final class FakePeer implements BattlePeer {
        private final String id;
        private final String name;
        private final List<JsonObject> inbox = new ArrayList<>();

        FakePeer(String id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public String playerId() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void send(JsonObject message) {
            inbox.add(message);
        }

        boolean has(String type) {
            return last(type) != null;
        }

        JsonObject last(String type) {
            for (int i = inbox.size() - 1; i >= 0; i--) {
                JsonObject message = inbox.get(i);
                if (type.equals(message.get("type").getAsString())) {
                    return message;
                }
            }
            return null;
        }
    }
}
