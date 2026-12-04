package edu.hitsz.aircraftwar.server.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * JSON 编解码的唯一入口。
 *
 * <p>为什么统一关掉 HTML 转义：昵称里可能出现 {@code <} 或中文标点，
 * 转义后的 {@code \u003c} 在日志里难读，且两端都是自家客户端，不需要 HTML 安全。
 */
public final class JsonUtil {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private JsonUtil() {
    }

    public static Gson gson() {
        return GSON;
    }

    /** 解析一行 JSON；非法输入抛 {@link com.google.gson.JsonSyntaxException}，由调用方决定回什么错误。 */
    public static JsonObject parse(String line) {
        return JsonParser.parseString(line).getAsJsonObject();
    }

    public static String toLine(JsonObject object) {
        return GSON.toJson(object);
    }
}
