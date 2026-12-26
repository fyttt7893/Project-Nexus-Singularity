#!/usr/bin/env bash
# 每分钟本地自动提交（远程 push 由 auto-backup.yml / 人工凭据接入后接管）
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT" || exit 1
while true; do
  git add -A >/dev/null 2>&1
  if ! git diff --cached --quiet 2>/dev/null; then
    git commit -q -m "auto-backup: $(date -u +%FT%TZ)" >/dev/null 2>&1
  fi
  sleep 60
done
