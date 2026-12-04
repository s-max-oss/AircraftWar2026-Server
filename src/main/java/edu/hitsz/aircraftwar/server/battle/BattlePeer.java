package edu.hitsz.aircraftwar.server.battle;

import com.google.gson.JsonObject;

/**
 * 房间眼里的"一个玩家"。
 *
 * <p>抽接口而不是直接依赖 {@link BattleConnection}：房间规则（配对、结算）是纯逻辑，
 * 单测里用假实现就能把"双方都死亡才结算"这类分支全部跑一遍，不需要真开 Socket。
 */
public interface BattlePeer {

    String playerId();

    String name();

    /** 发送一条消息；实现方负责线程安全与换行分帧。 */
    void send(JsonObject message);
}
