import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 手动联调用的最小双客户端：不开 Android，直接按协议打一局。
 *
 * <p>用法：先 `gradlew run` 起服务端，再
 * `javac -encoding UTF-8 tools/BattleSmokeClient.java -d tools/out`
 * `java -cp tools/out BattleSmokeClient`。
 */
public final class BattleSmokeClient {

    private static final String HOST = "127.0.0.1";
    private static final int PORT = 8888;
    private static final String ROOM = "123456";

    public static void main(String[] args) throws Exception {
        Thread p1 = new Thread(new Player("p1", "玩家1", 300), "p1");
        Thread p2 = new Thread(new Player("p2", "玩家2", 150), "p2");
        p1.start();
        Thread.sleep(300);
        p2.start();
        p1.join();
        p2.join();
        System.out.println("SMOKE DONE");
    }

    private static final class Player implements Runnable {
        private final String id;
        private final String name;
        private final int finalScore;

        Player(String id, String name, int finalScore) {
            this.id = id;
            this.name = name;
            this.finalScore = finalScore;
        }

        @Override
        public void run() {
            try (Socket socket = new Socket(HOST, PORT)) {
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                out.println("{\"type\":\"HELLO\",\"playerId\":\"" + id + "\",\"name\":\"" + name + "\"}");
                out.println("{\"type\":\"JOIN\",\"roomId\":\"" + ROOM + "\",\"difficulty\":2}");

                String line;
                while ((line = in.readLine()) != null) {
                    System.out.println("[" + id + "] <- " + line);
                    if (line.contains("\"START\"")) {
                        for (int i = 1; i <= 3; i++) {
                            int score = finalScore * i / 3;
                            out.println("{\"type\":\"STATE\",\"score\":" + score
                                    + ",\"hp\":100,\"kills\":" + i + ",\"alive\":true}");
                            Thread.sleep(80);
                        }
                        out.println("{\"type\":\"DEAD\"}");
                    }
                    if (line.contains("\"OVER\"")) {
                        break;
                    }
                }
            } catch (Exception e) {
                System.out.println("[" + id + "] ERROR " + e);
            }
        }
    }
}
