#!/bin/bash
# 启动脚本 - 同时启动前端和后端

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

# 设置环境变量：请在运行前通过外部环境注入真实密钥
export ARK_API_KEY="${ARK_API_KEY:-}"
FRONTEND_DIR="${FRONTEND_DIR:-$SCRIPT_DIR/frontend}"

echo "=========================================="
echo "中医古籍标引系统"
echo "=========================================="

# 清理函数
cleanup() {
    echo ""
    echo "正在停止服务..."
    if [ ! -z "$FRONTEND_PID" ]; then
        kill $FRONTEND_PID 2>/dev/null
        echo "前端已停止"
    fi
    if [ ! -z "$BACKEND_PID" ]; then
        kill $BACKEND_PID 2>/dev/null
        echo "后端已停止"
    fi
    exit 0
}

trap cleanup SIGINT SIGTERM

# 启动前端
echo "启动前端服务..."
if [ ! -d "$FRONTEND_DIR" ]; then
    echo "前端目录不存在: $FRONTEND_DIR"
    cleanup
fi
cd "$FRONTEND_DIR"
python server.py &
FRONTEND_PID=$!
echo "前端已启动 (PID: $FRONTEND_PID)"
echo "前端地址: http://localhost:8000"

# 回到后端目录
cd "$SCRIPT_DIR"

# 启动后端
echo ""
echo "启动后端服务..."
echo "后端地址: http://localhost:6008"
echo "=========================================="
echo "按 Ctrl+C 停止所有服务"
echo "=========================================="

# 使用Maven Wrapper编译并运行
if [ -f "./mvnw" ]; then
    chmod +x ./mvnw
    
    # 检查是否已经打包
    if [ ! -f "target/tcm-indexing-1.0.0.jar" ]; then
        echo "首次运行，正在编译打包（可能需要几分钟）..."
        ./mvnw clean package -DskipTests -q
        if [ $? -ne 0 ]; then
            echo "编译失败"
            cleanup
        fi
    fi
    
    echo "启动Java后端..."
    java -jar target/tcm-indexing-1.0.0.jar &
    BACKEND_PID=$!
else
    echo "请确保mvnw文件存在"
    cleanup
fi

# 等待后端进程
wait $BACKEND_PID
