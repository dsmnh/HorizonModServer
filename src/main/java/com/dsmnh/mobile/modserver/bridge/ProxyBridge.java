package com.dsmnh.mobile.modserver.bridge;

import com.dsmnh.mobile.modserver.HorizonModServer;
import com.dsmnh.mobile.modserver.node.NodeJson;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 代理桥客户端：向 HorizonBridge 的本地 socket 上报 TAB 数据。
 *
 * <p>协议为「一行 JSON 请求、一行 JSON 响应」，op 为 {@code tab_source} 与 {@code tab_teams}。
 * 单次请求使用一个短连接，调用方须置于后台线程；失败只记一次日志，不向调用方抛异常。
 */
public final class ProxyBridge {

    private static final int CONNECT_TIMEOUT_MS = 2000;
    private static final int READ_TIMEOUT_MS = 4000;
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    private ProxyBridge() {
    }

    /**
     * 上报本服 ServerUtilities 的 TAB 页眉页脚，代理按子服缓存后下发。
     *
     * @param server 子服名；留空时由代理按 {@code port} 反查，查不到才落到通配键
     * @param port   本服监听端口，用于代理反查子服名；不大于 0 时不提供
     * @param header 为 null 表示不动页眉
     * @param footer 为 null 表示不动页脚
     */
    public static boolean pushTabSource(BridgeConfig cfg, String server, int port,
            String header, String footer) {
        if (cfg == null || !cfg.enabled) {
            return false;
        }
        if (header == null && footer == null) {
            return false;
        }
        ObjectNode req = base(cfg, "tab_source", server, port);
        if (header != null) {
            req.put("header", header);
        }
        if (footer != null) {
            req.put("footer", footer);
        }
        return send(cfg, req, "tab_source");
    }

    /**
     * 上报「玩家名 → 组名 + 制表符 + 队伍色码 + 制表符 + 电压」，供代理拼 TAB 文案。
     *
     * @param teams 玩家名到取值的映射，空表表示本服当前没有可显示内容
     */
    public static boolean pushTeams(BridgeConfig cfg, String server, int port, Map<String, String> teams) {
        if (cfg == null || !cfg.enabled || teams == null) {
            return false;
        }
        ObjectNode req = base(cfg, "tab_teams", server, port);
        ObjectNode table = req.putObject("teams");
        for (Map.Entry<String, String> entry : teams.entrySet()) {
            table.put(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
        }
        return send(cfg, req, "tab_teams");
    }

    private static ObjectNode base(BridgeConfig cfg, String op, String server, int port) {
        ObjectNode req = NodeJson.object();
        req.put("op", op);
        req.put("secret", cfg.secret);
        req.put("server", server == null ? "" : server);
        if (port > 0) {
            req.put("port", port);
        }
        return req;
    }

    private static boolean send(BridgeConfig cfg, ObjectNode req, String op) {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(cfg.host, cfg.port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            out.write(new String(NodeJson.write(req), StandardCharsets.UTF_8));
            out.write("\n");
            out.flush();

            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null) {
                fail(op, "代理未返回响应");
                return false;
            }
            JsonNode node = NodeJson.MAPPER.readTree(line);
            if (node != null && node.path("ok").asBoolean(false)) {
                return true;
            }
            fail(op, node == null ? "响应无法解析"
                    : "代理返回失败：" + NodeJson.strOf(node, "error", ""));
            return false;
        } catch (Throwable t) {
            fail(op, t.toString());
            return false;
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
                // 关闭异常不影响本次结果
            }
        }
    }

    private static void fail(String op, String detail) {
        if (FAILURE_LOGGED.compareAndSet(false, true)) {
            HorizonModServer.LOG.warn("代理桥 {} 上报失败（{}）：TAB 维持代理侧文案，"
                    + "后续同类失败不再记录", op, detail);
        }
    }
}
