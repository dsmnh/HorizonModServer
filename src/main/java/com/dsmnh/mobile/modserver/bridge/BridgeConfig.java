package com.dsmnh.mobile.modserver.bridge;

/**
 * 代理桥连接参数（配置 {@code [bridge]} 段）。
 * 缺省值与取值范围在此收敛，便于在不加载游戏的单测中覆盖。
 */
public final class BridgeConfig {

    /** 代理与子服同机部署。 */
    public static final String DEFAULT_HOST = "127.0.0.1";
    /** 与 HorizonBridge 的 {@code port} 缺省值一致。 */
    public static final int DEFAULT_PORT = 44445;
    /** 与 HorizonBridge 的 {@code secret} 缺省值一致。 */
    public static final String DEFAULT_SECRET = "horizon-bridge";

    public final boolean enabled;
    public final String host;
    public final int port;
    public final String secret;

    private BridgeConfig(boolean enabled, String host, int port, String secret) {
        this.enabled = enabled;
        this.host = host;
        this.port = port;
        this.secret = secret;
    }

    /** 缺省不启用：未配置时不产生连接尝试。 */
    public static BridgeConfig defaults() {
        return new BridgeConfig(false, DEFAULT_HOST, DEFAULT_PORT, DEFAULT_SECRET);
    }

    /** 收敛配置值：空白地址、越界端口与空密钥回落到缺省值。 */
    public static BridgeConfig of(boolean enabled, String host, int port, String secret) {
        String h = host == null ? "" : host.trim();
        if (h.isEmpty()) {
            h = DEFAULT_HOST;
        }
        int p = port < 1 || port > 65535 ? DEFAULT_PORT : port;
        String s = secret == null ? "" : secret.trim();
        if (s.isEmpty()) {
            s = DEFAULT_SECRET;
        }
        return new BridgeConfig(enabled, h, p, s);
    }
}
