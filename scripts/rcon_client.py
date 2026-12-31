#!/usr/bin/env python3
"""最小 RCON 客户端（协议实现：Source RCON，长度/请求ID/类型/载荷/双NUL）。
用法: python3 rcon_client.py <host> <port> <password> <command> [command ...]
输出: 每条命令的响应（ASCII/latin-1 安全打印）。认证失败退出码 2。"""
import socket
import struct
import sys

SERVERDATA_AUTH = 3
SERVERDATA_AUTH_RESPONSE = 2
SERVERDATA_EXECCOMMAND = 2
SERVERDATA_RESPONSE_VALUE = 0


def pack(req_id, ptype, payload):
    body = struct.pack("<ii", req_id, ptype) + payload.encode("utf-8") + b"\x00\x00"
    return struct.pack("<i", len(body)) + body


def read_packet(sock):
    raw = b""
    while len(raw) < 4:
        chunk = sock.recv(4 - len(raw))
        if not chunk:
            raise ConnectionError("rcon closed")
        raw += chunk
    (length,) = struct.unpack("<i", raw)
    body = b""
    while len(body) < length:
        chunk = sock.recv(length - len(body))
        if not chunk:
            raise ConnectionError("rcon closed mid-packet")
        body += chunk
    req_id, ptype = struct.unpack("<ii", body[:8])
    return req_id, ptype, body[8:-2]


def main():
    host, port, password = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    commands = sys.argv[4:]
    if not commands:
        print("no command", file=sys.stderr)
        return 2
    sock = socket.create_connection((host, port), timeout=30)
    sock.settimeout(30)
    try:
        sock.sendall(pack(1, SERVERDATA_AUTH, password))
        rid, ptype, _ = read_packet(sock)
        if ptype == SERVERDATA_AUTH_RESPONSE and rid == -1:
            print("AUTH FAILED", file=sys.stderr)
            return 2
        # 某些服务端先回 RESPONSE_VALUE 再回 AUTH_RESPONSE
        if ptype == SERVERDATA_RESPONSE_VALUE:
            rid, ptype, _ = read_packet(sock)
        if ptype != SERVERDATA_AUTH_RESPONSE:
            print("unexpected auth response type=%d" % ptype, file=sys.stderr)
            return 2
        for i, cmd in enumerate(commands):
            sock.sendall(pack(100 + i, SERVERDATA_EXECCOMMAND, cmd))
            rid, ptype, payload = read_packet(sock)
            text = payload.decode("utf-8", "replace")
            print(">>> %s\n%s" % (cmd, text if text.strip() else "(empty response)"))
            print("-" * 60)
        return 0
    finally:
        sock.close()


if __name__ == "__main__":
    sys.exit(main())
