@echo off
chcp 65001 >nul
cd /d "%~dp0"

if not exist "build\install\AircraftWarServer\bin\AircraftWarServer.bat" (
    echo [首次运行] 正在构建服务端...
    call gradlew.bat installDist
    if errorlevel 1 (
        echo 构建失败，请检查上面的错误。
        pause
        exit /b 1
    )
)

echo ============================================
echo  AircraftWarServer
echo    对战 TCP : 8888
echo    云榜 HTTP: 8080
echo    数据文件 : %CD%\ranks.db
echo  Ctrl+C 停止服务
echo ============================================
call "build\install\AircraftWarServer\bin\AircraftWarServer.bat"
pause
