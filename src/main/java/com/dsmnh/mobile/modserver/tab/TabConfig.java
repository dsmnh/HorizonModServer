package com.dsmnh.mobile.modserver.tab;

/**
 * TAB 上报参数（配置 {@code [tab]} 段）。
 * 缺省值与取值范围在此收敛，便于在不加载游戏的单测中覆盖。
 */
public final class TabConfig {

    /** 60 秒（20 tps）。代理的缓存只在内存里，周期重发用于代理重启后恢复。 */
    public static final int DEFAULT_INTERVAL_TICKS = 1200;

    public final boolean enabled;
    public final int intervalTicks;
    public final boolean voltage;

    private TabConfig(boolean enabled, int intervalTicks, boolean voltage) {
        this.enabled = enabled;
        this.intervalTicks = intervalTicks;
        this.voltage = voltage;
    }

    /** 缺省启用：代理桥未启用时上报器整体不创建，不会产生运行开销。 */
    public static TabConfig defaults() {
        return new TabConfig(true, DEFAULT_INTERVAL_TICKS, true);
    }

    /** 收敛配置值：间隔不为正时回落到缺省值。 */
    public static TabConfig of(boolean enabled, int intervalTicks, boolean voltage) {
        int ticks = intervalTicks < 1 ? DEFAULT_INTERVAL_TICKS : intervalTicks;
        return new TabConfig(enabled, ticks, voltage);
    }
}
