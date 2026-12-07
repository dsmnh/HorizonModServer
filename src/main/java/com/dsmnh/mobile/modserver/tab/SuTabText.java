package com.dsmnh.mobile.modserver.tab;

import com.dsmnh.mobile.modserver.HorizonModServer;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 读取 ServerUtilities 配置里的 TAB 页眉页脚（{@code serverutilities.cfg}）。
 *
 * <p>反射是为了不引入对 ServerUtilities 的硬依赖：未安装时整体跳过文案上报。
 * 字段路径 {@code ServerUtilitiesConfig.tab.headerText/footerText} 为 public 实例字段，
 * {@code tab} 为 public static 字段，已对 2.4.22 与 2.5.4 两个版本确认。
 */
public final class SuTabText {

    private static final String CONFIG_CLASS = "serverutils.ServerUtilitiesConfig";

    private static final AtomicBoolean MISSING_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    private SuTabText() {
    }

    /** 返回 {@code {headerText, footerText}}；未安装 ServerUtilities 或读取失败时返回 null。 */
    public static String[] read() {
        try {
            Object tab = Class.forName(CONFIG_CLASS).getField("tab").get(null);
            if (tab == null) {
                return null;
            }
            Class<?> type = tab.getClass();
            String header = (String) type.getField("headerText").get(tab);
            String footer = (String) type.getField("footerText").get(tab);
            return new String[] {header, footer};
        } catch (ClassNotFoundException e) {
            if (MISSING_LOGGED.compareAndSet(false, true)) {
                HorizonModServer.LOG.info("未发现 ServerUtilities，跳过 TAB 文案上报");
            }
            return null;
        } catch (Throwable t) {
            if (FAILURE_LOGGED.compareAndSet(false, true)) {
                HorizonModServer.LOG.warn("读取 ServerUtilities 的 TAB 文案失败（{}），"
                        + "后续同类失败不再记录", t.toString());
            }
            return null;
        }
    }
}
