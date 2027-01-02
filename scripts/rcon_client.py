#!/usr/bin/env python3
"""最小 RCON 客户端（协议实现：Source RCON，长度/请求ID/类型/载荷/双NUL）。
用法: python3 rcon_client.py <host> <port> <password> <command> [command ...]
输出: 每条命令的响应（ASCII/latin-1 安全打印）+ 末行 RCON-SUMMARY 汇总。
退出码: 0=全部命令收到响应；1=会话不完整（超时/断连/发送失败）；
        2=认证失败（或未提供命令）。

R6-12（SA-6.12）会话加固——round_16 "rcon.log 只落 6/9" 排查结论（详见
progress/round_6_agent_12.md）：该次并非会话截断，而是旧 6 命令数组与新 9 命令
数组的版本错位（服务端 RCON 线程 08:24:12 同秒起落、6 段响应逐条对齐、4 次
bridge dispatch = 6 条中全部 Bukkit 桥接命令，list/nexus diag 走 vanilla 路径无
分发行）。但旧实现确有四处可致「真截断」的缺陷，本版逐条修复（RCON 请求-响应
严格串行：发一条、等一条响应、再发下一条）：
  1) 每条命令只读一个响应包：Source RCON 多包响应以空 RESPONSE_VALUE 收尾，
     只读一包会让后续命令响应整体错位一格、末条命令读到超时。现 read_response()
     首包后按短超时续读，遇「非空载荷后的空包」（终止包）即停，多包载荷按协议
     原样拼接。
  2) 单条命令异常（超时/断连）会中断整个循环，剩余命令永不发送：现逐条
     try/except——记 traceback + "!!! NO RESPONSE / SEND FAILED" 行后继续剩余
     命令，并尽最大努力排空残留响应（drain_stale）避免污染下一条命令的响应面。
  3) stdout 重定向为块缓冲，进程被杀时段落丢失：现逐条 flush 落盘。
  4) 无汇总行，截断对 harness 不可见：现末行 RCON-SUMMARY sent=N received=M，
     received<命令数时退出码 1（master_test_runner_v8.sh [7/8] 段按非零记
     FAIL RCON，截断不再静默通过）。
超时：连接 30s / 认证 10s / 每命令首包 5s（CMD_TIMEOUT）/ 多包续读 0.5s。"""
import socket
import struct
import sys
import traceback

SERVERDATA_AUTH = 3
SERVERDATA_AUTH_RESPONSE = 2
SERVERDATA_EXECCOMMAND = 2
SERVERDATA_RESPONSE_VALUE = 0

CONNECT_TIMEOUT = 30.0
AUTH_TIMEOUT = 10.0
CMD_TIMEOUT = 5.0          # 每条命令首个响应包等待上限（SA-6.12 契约：5s）
DRAIN_TIMEOUT = 0.5        # 多包响应续读窗口（读到终止包或超时即停）
STALE_DRAIN_TIMEOUT = 0.2  # 异常后排空残留响应的单包读超时
MAX_PACKET = 4 * 1024 * 1024
MAX_RESPONSE_PACKETS = 64  # 单命令响应包数上限（防服务端异常泛洪）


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
    if length < 10 or length > MAX_PACKET:
        # 10 = req_id(4) + type(4) + 双NUL(2)；越界长度意味着流已错位/垃圾数据
        raise ValueError("bad rcon packet length=%d" % length)
    body = b""
    while len(body) < length:
        chunk = sock.recv(length - len(body))
        if not chunk:
            raise ConnectionError("rcon closed mid-packet")
        body += chunk
    req_id, ptype = struct.unpack("<ii", body[:8])
    return req_id, ptype, body[8:-2]


def read_response(sock, req_id):
    """读取一条命令的完整响应（Source RCON：多包响应以空 RESPONSE_VALUE 收尾）。

    首包等待 CMD_TIMEOUT；之后每包等待 DRAIN_TIMEOUT，读到「已有非空载荷后的
    空包」视为终止包立即返回，超时亦返回。首包为空时不立即判定——既可能是单空包
    响应（round_16 luckperms 形态），也可能是上一条命令迟到多出的空终止包——
    继续在续读窗口内等真响应。多包载荷按协议原样拼接（服务端可在任意字节处分包）。
    """
    parts = []
    expect_first = True
    for _ in range(MAX_RESPONSE_PACKETS):
        sock.settimeout(CMD_TIMEOUT if expect_first else DRAIN_TIMEOUT)
        try:
            got_id, _ptype, payload = read_packet(sock)
        except socket.timeout:
            if expect_first:
                raise  # 首包超时 = 本条命令无响应：抛给调用方记异常并继续剩余命令
            break         # 续读窗口超时 = 响应已收完（无终止包的服务端形态）
        if expect_first and got_id != req_id:
            print("WARN: rcon response id mismatch: got %d want %d" % (got_id, req_id),
                  file=sys.stderr, flush=True)
        expect_first = False
        if payload:
            parts.append(payload)
        elif parts:
            break  # 非空载荷后的空包 = Source RCON 多包响应终止包
        # 首包为空：单空包响应或迟到终止包，续读窗口内继续等
    return b"".join(parts).decode("utf-8", "replace")


def drain_stale(sock):
    """命令异常后尽最大努力排空残留响应包，避免污染下一条命令的响应面。"""
    for _ in range(4):
        sock.settimeout(STALE_DRAIN_TIMEOUT)
        try:
            read_packet(sock)
        except Exception:
            return


def auth(sock, password):
    sock.settimeout(AUTH_TIMEOUT)
    sock.sendall(pack(1, SERVERDATA_AUTH, password))
    rid, ptype, _ = read_packet(sock)
    if ptype == SERVERDATA_AUTH_RESPONSE and rid == -1:
        return False
    # 某些服务端先回 RESPONSE_VALUE 再回 AUTH_RESPONSE
    if ptype == SERVERDATA_RESPONSE_VALUE:
        rid, ptype, _ = read_packet(sock)
    if ptype != SERVERDATA_AUTH_RESPONSE:
        raise ConnectionError("unexpected auth response type=%d" % ptype)
    return True


def main():
    host, port, password = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    commands = sys.argv[4:]
    if not commands:
        print("no command", file=sys.stderr, flush=True)
        return 2
    sent = received = 0
    try:
        sock = socket.create_connection((host, port), timeout=CONNECT_TIMEOUT)
    except Exception:
        traceback.print_exc()
        print("RCON-SUMMARY sent=0 received=0", flush=True)
        return 1
    try:
        try:
            authed = auth(sock, password)
        except Exception:
            traceback.print_exc()
            print("!!! AUTH ERROR", flush=True)
            return 2
        if not authed:
            print("AUTH FAILED", file=sys.stderr, flush=True)
            return 2
        # 请求-响应严格串行：发一条、等一条（含多包/空响应）、再发下一条。
        for i, cmd in enumerate(commands):
            req_id = 100 + i
            try:
                sock.settimeout(CMD_TIMEOUT)
                sock.sendall(pack(req_id, SERVERDATA_EXECCOMMAND, cmd))
                sent += 1
            except Exception:
                traceback.print_exc()
                print("!!! SEND FAILED: %r" % cmd, flush=True)
                continue
            try:
                text = read_response(sock, req_id)
                received += 1
                print(">>> %s\n%s" % (cmd, text if text.strip() else "(empty response)"),
                      flush=True)
                print("-" * 60, flush=True)
            except Exception:
                traceback.print_exc()
                print("!!! NO RESPONSE: %r" % cmd, flush=True)
                drain_stale(sock)
        return 0 if received == len(commands) else 1
    finally:
        print("RCON-SUMMARY sent=%d received=%d" % (sent, received), flush=True)
        sock.close()


if __name__ == "__main__":
    sys.exit(main())
