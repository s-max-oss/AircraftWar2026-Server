# AircraftWarServer

《软件构造实践》实验五的独立 Java 服务端：纯 JDK，不依赖 Spring。

- `8888/tcp`：联机对战（`ServerSocket`，一行一 JSON，`\n` 分帧）
- `8080/http`：云排行榜（JDK `HttpServer`）+ 健康检查
- 存储：SQLite（`ranks.db`，运行目录下自动创建）

## 跑起来

```powershell
cd D:\dev\AircraftWarServer
.\gradlew.bat run          # 开发期
.\gradlew.bat test         # 单测
.\gradlew.bat installDist  # 打包到 build\install\AircraftWarServer\bin\
```

启动后应看到：

```
[Battle] listen 0.0.0.0:8888
[Ranking] http://0.0.0.0:8080  /api/ranks /health
```

## 客户端怎么连

- 模拟器：`10.0.2.2:8888`（对战）、`http://10.0.2.2:8080`（云榜）
- 真机：PC 局域网 IP，防火墙放行 8888/8080

## 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/ranks` | 上传成绩 `{"name":"孙驰","score":980,"difficulty":2}` |
| GET | `/api/ranks?limit=20` | 按分数降序返回榜单 |
| GET | `/health` | `{"status":"ok"}` |

## 协议

与客户端 `core/battle` 同源，消息类型与字段见客户端仓库 `docs/18-S4网络对战实施计划.md` §3.3。

## Windows 控制台提示

启动脚本在 Windows 控制台输出中文昵称时可能显示乱码（控制台代码页 936 与 UTF-8 不一致）。
演示前先执行 `chcp 65001` 再启动；协议与 HTTP 数据本身按 UTF-8 收发，不受影响（已实测中文往返正确）。
