package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonObject;

/**
 * 对战协议的消息类型与构造器。
 *
 * <p>与客户端 {@code core/battle/BattleProtocol} 必须同源改；协议口径见
 * 客户端仓库 {@code docs/18-S4网络对战实施计划.md} §3.3。
 *
 * <p>传输约定：一行一 JSON、UTF-8、{@code \n} 分帧。客户端 {@code println} 发送、
 * 服务端 {@code readLine} 接收；消息值里的换行由 Gson 自动转义，不会破坏分帧。
 */
public final class BattleMessageCodec {

    // ===== 客户端 -> 服务端 =====
    public static final String HELLO = "HELLO";
    /** 建房：服务端生成房间号并回 ROOM。 */
    public static final String CREATE = "CREATE";
    public static final String JOIN = "JOIN";
    public static final String STATE = "STATE";
    public static final String DEAD = "DEAD";
    public static final String LEAVE = "LEAVE";
    public static final String PING = "PING";

    // ===== 服务端 -> 客户端 =====
    public static final String WELCOME = "WELCOME";
    public static final String ROOM = "ROOM";
    public static final String START = "START";
    public static final String OPPONENT = "OPPONENT";
    public static final String PEER_DEAD = "PEER_DEAD";
    public static final String PEER_LEFT = "PEER_LEFT";
    public static final String OVER = "OVER";
    public static final String ERROR = "ERROR";
    public static final String PONG = "PONG";

    private BattleMessageCodec() {
    }

    public static JsonObject create(String type) {
        JsonObject message = new JsonObject();
        message.addProperty("type", type);
        return message;
    }

    public static String typeOf(JsonObject message) {
        return message.has("type") ? message.get("type").getAsString() : "";
    }

    public static JsonObject error(String code, String message) {
        JsonObject error = create(ERROR);
        error.addProperty("code", code);
        error.addProperty("message", message);
        return error;
    }
}
