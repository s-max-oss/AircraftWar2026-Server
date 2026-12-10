package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 房间规则单测：不开 Socket，用假 peer 把"双方都死亡才结算"的分支全部走一遍。
 */
public class BattleRoomTest {

    private static final long TIMEOUT = 10 * 60 * 1000L;

    @Test
    public void startCarriesSameSeedForBothPlayers() {
        BattleRoom room = new BattleRoom("123456", 2, TIMEOUT);
        FakePeer a = new FakePeer("p1", "A");
        FakePeer b = new FakePeer("p2", "B");

        room.addPeer(a);
        room.addPeer(b);

        JsonObject startA = a.last(BattleMessageCodec.START);
        JsonObject startB = b.last(BattleMessageCodec.START);
        assertNotNull(startA);
        assertNotNull(startB);
        // S5 增强：同房的双方拿到同一个 seed，才能打同一关。
        assertEquals(startA.get("seed").getAsLong(), startB.get("seed").getAsLong());
    }

    @Test
    public void secondPeerStartsBattle() {
        BattleRoom room = new BattleRoom("123456", 2, TIMEOUT);
        FakePeer a = new FakePeer("p1", "A");
        FakePeer b = new FakePeer("p2", "B");

        assertEquals(BattleRoom.JoinResult.OK, room.addPeer(a));
        assertFalse(a.has(BattleMessageCodec.START));

        assertEquals(BattleRoom.JoinResult.OK, room.addPeer(b));
        assertTrue(a.has(BattleMessageCodec.START));
        assertTrue(b.has(BattleMessageCodec.START));
        assertEquals(2, room.playerCount());

        assertEquals(BattleRoom.JoinResult.FULL,
                room.addPeer(new FakePeer("p3", "C")));
    }

    @Test
    public void stateIsForwardedToOpponentOnly() {
        Fixture fixture = new Fixture();

        JsonObject state = BattleMessageCodec.create(BattleMessageCodec.STATE);
        state.addProperty("score", 350);
        state.addProperty("hp", 80);
        state.addProperty("kills", 3);
        state.addProperty("alive", true);
        fixture.room.onState(fixture.a, state);

        JsonObject opponent = fixture.b.last(BattleMessageCodec.OPPONENT);
        assertNotNull(opponent);
        assertEquals(350, opponent.get("score").getAsInt());
        assertEquals(3, opponent.get("kills").getAsInt());
        assertNull(fixture.a.last(BattleMessageCodec.OPPONENT));
    }

    @Test
    public void oneDeadDoesNotFinish() {
        Fixture fixture = new Fixture();
        fixture.room.onDead(fixture.a);

        assertFalse(fixture.room.isFinished());
        assertTrue(fixture.b.has(BattleMessageCodec.PEER_DEAD));
        assertFalse(fixture.b.has(BattleMessageCodec.OVER));
    }

    @Test
    public void bothDeadSettlesWithHigherScore() {
        Fixture fixture = new Fixture();
        fixture.sendState(fixture.a, 100, 10);
        fixture.sendState(fixture.b, 50, 5);

        fixture.room.onDead(fixture.a);
        fixture.room.onDead(fixture.b);

        assertTrue(fixture.room.isFinished());
        JsonObject over = fixture.a.last(BattleMessageCodec.OVER);
        assertNotNull(over);
        assertEquals("p1", over.get("winnerId").getAsString());
        assertEquals(2, over.getAsJsonArray("players").size());
    }

    @Test
    public void deadMessageCarriesFinalScoreInsteadOfLastState() {
        Fixture fixture = new Fixture();
        // 最后一次 STATE 是旧成绩；DEAD 才是死亡瞬间的最终成绩。
        fixture.sendState(fixture.a, 10, 1);
        fixture.sendState(fixture.b, 20, 2);

        fixture.room.onDead(fixture.a, 40, 4);
        fixture.room.onDead(fixture.b, 20, 2);

        JsonObject over = fixture.a.last(BattleMessageCodec.OVER);
        assertNotNull(over);
        assertEquals("p1", over.get("winnerId").getAsString());
        JsonArray players = over.getAsJsonArray("players");
        assertEquals(40, players.get(0).getAsJsonObject().get("score").getAsInt());
        assertEquals(4, players.get(0).getAsJsonObject().get("kills").getAsInt());
    }

    @Test
    public void equalScoreIsBrokenBySurvivalTime() throws InterruptedException {
        Fixture fixture = new Fixture();
        fixture.sendState(fixture.a, 100, 10);
        fixture.sendState(fixture.b, 100, 10);

        fixture.room.onDead(fixture.a);
        Thread.sleep(10);
        fixture.room.onDead(fixture.b);

        JsonObject over = fixture.b.last(BattleMessageCodec.OVER);
        assertNotNull(over);
        // A 先死，存活时间短；同分时 B 胜。
        assertEquals("p2", over.get("winnerId").getAsString());
    }

    @Test
    public void timeoutSettlesAsDrawWhenScoresEqual() {
        BattleRoom room = new BattleRoom("000001", 2, 0L);
        FakePeer a = new FakePeer("p1", "A");
        FakePeer b = new FakePeer("p2", "B");
        room.addPeer(a);
        room.addPeer(b);

        room.checkTimeout(System.currentTimeMillis());

        assertTrue(room.isFinished());
        JsonObject over = a.last(BattleMessageCodec.OVER);
        assertNotNull(over);
        assertTrue(over.get("winnerId").isJsonNull());
    }

    @Test
    public void peerLeftSettlesRemainingPlayer() {
        Fixture fixture = new Fixture();
        fixture.sendState(fixture.a, 80, 8);
        fixture.room.onPeerLeft(fixture.a);

        assertTrue(fixture.room.isFinished());
        JsonObject over = fixture.b.last(BattleMessageCodec.OVER);
        assertNotNull(over);
        assertEquals("p2", over.get("winnerId").getAsString());
        assertTrue(fixture.b.has(BattleMessageCodec.PEER_LEFT));
    }

    private static final class Fixture {
        final BattleRoom room = new BattleRoom("654321", 2, TIMEOUT);
        final FakePeer a = new FakePeer("p1", "A");
        final FakePeer b = new FakePeer("p2", "B");

        Fixture() {
            room.addPeer(a);
            room.addPeer(b);
        }

        void sendState(FakePeer peer, int score, int kills) {
            JsonObject state = BattleMessageCodec.create(BattleMessageCodec.STATE);
            state.addProperty("score", score);
            state.addProperty("hp", 100);
            state.addProperty("kills", kills);
            state.addProperty("alive", true);
            room.onState(peer, state);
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
