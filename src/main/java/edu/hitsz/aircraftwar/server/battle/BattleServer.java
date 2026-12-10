package edu.hitsz.aircraftwar.server.battle;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 对战入口：监听 8888，每条连接开一个线程。
 *
 * <p>对应课件 p12/p15 的写法：{@code ServerSocket.accept()} 之后立刻丢给子线程，
 * 主线程继续 accept，避免一个慢客户端卡住所有人。
 *
 * <p>数据流：accept 得到 Socket ──▶ 每条连接一个 {@link BattleConnection} 线程
 * ──▶ {@code readLine} 循环 ──▶ 交给 {@link BattleRoomManager} / {@link BattleRoom}。
 * 主线程不读写报文，只负责接受连接。
 */
public final class BattleServer implements Runnable {

    private static final Logger LOG = Logger.getLogger(BattleServer.class.getName());

    private final int port;
    private final BattleRoomManager manager;
    private volatile boolean running = true;
    private ServerSocket serverSocket;

    public BattleServer(int port, BattleRoomManager manager) {
        this.port = port;
        this.manager = manager;
    }

    @Override
    public void run() {
        try {
            serverSocket = new ServerSocket();
            // 绑 0.0.0.0：模拟器从 10.0.2.2 访问，真机从局域网 IP 访问，都要能连上。
            serverSocket.bind(new InetSocketAddress("0.0.0.0", port));
            LOG.info("[Battle] listen 0.0.0.0:" + port);
            while (running) {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                new Thread(new BattleConnection(socket, manager),
                        "battle-conn-" + socket.getPort()).start();
            }
        } catch (IOException e) {
            if (running) {
                LOG.log(Level.SEVERE, "[Battle] accept failed", e);
            }
        } finally {
            close();
        }
    }

    public void stop() {
        running = false;
        close();
    }

    private void close() {
        ServerSocket socket = serverSocket;
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 进程退出路径，关闭失败无需处理
            }
        }
    }
}
