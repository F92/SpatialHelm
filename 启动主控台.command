#!/bin/bash
set -eu
cd "$(dirname "$0")"
export PATH="$PWD/.tools/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"
if ! command -v node >/dev/null; then
  echo "没有找到 Node.js，请安装支持 Zstandard 的版本。"
  exit 1
fi
node bridge/setup-agents.mjs --status
echo "钩子首次安装后，请重开已启动的桌面客户端。仅监控的会话不能直接拦截审批。"
if ! test -s .private/server.json; then
  echo "请先按 README 完成 USB 配对。"
  exit 1
fi
if lsof -nP -iTCP:8796 -sTCP:LISTEN >/dev/null 2>&1; then
  echo "端口 8796 已在使用，请检查 SpatialHelm 服务是否已经启动。"
  exit 0
fi
echo "SpatialHelm · 保持此窗口打开。按 Control-C 停止服务并释放等待中的审批。"
exec node bridge/server.mjs
