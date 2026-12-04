package edu.hitsz.aircraftwar.server.ranking;

/**
 * 云榜的一条记录（服务端视角）。
 *
 * <p>客户端 {@code GameRecord} 有十几列，云榜只需要展示用的四列：
 * 名字、分数、开局难度、记录时间。字段少是刻意的——榜单不承担本地记录的完整语义。
 */
public final class RankEntry {

    private final String name;
    private final int score;
    private final int difficulty;
    private final long recordTime;

    public RankEntry(String name, int score, int difficulty, long recordTime) {
        this.name = name;
        this.score = score;
        this.difficulty = difficulty;
        this.recordTime = recordTime;
    }

    public String name() {
        return name;
    }

    public int score() {
        return score;
    }

    public int difficulty() {
        return difficulty;
    }

    public long recordTime() {
        return recordTime;
    }
}
