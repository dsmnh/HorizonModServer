package com.dsmnh.mobile.modserver.compat;

import com.dsmnh.mobile.modserver.HorizonModServer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 聊天模组兼容层：反射读取队伍名、队伍颜色、电压档位与世界名，并调用跨服公屏渲染桥。
 *
 * <p>不引入编译期依赖，聊天模组缺失或版本不匹配时各入口返回空值，不向调用方抛异常。
 * 电压计算要读 BetterQuesting 任务库（读操作无锁），只能在主线程经 {@link #primeVoltage}
 * 预热；{@link #voltage} 只读缓存，可在后台线程调用。
 */
public final class ChatCompat {

    private static final String TEAM_INFO = "com.dsmnh.mobile.chat.chat.TeamInfo";
    private static final String VOLTAGE_INFO = "com.dsmnh.mobile.chat.chat.VoltageInfo";
    private static final String CHAT_FORMAT = "com.dsmnh.mobile.chat.chat.ChatFormat";
    private static final String CHAT_RELAY = "com.dsmnh.mobile.chat.relay.ChatRelay";

    private static final AtomicBoolean VOLTAGE_WARNED = new AtomicBoolean();

    private static boolean checked;
    private static boolean teamAvailable;
    private static Method mTeamOf;
    private static Field fName;
    private static Field fColor;
    private static Field fSource;
    private static Method mVoltageLabel;
    private static Method mVoltageRefresh;
    private static Method mWorldName;
    private static Method mRenderNodeMessage;

    private ChatCompat() {
    }

    /** 一条队伍信息：颜色可能为空串，由调用方补缺省色。 */
    public static final class Team {
        public final String name;
        public final String color;
        public final String source;

        Team(String name, String color, String source) {
            this.name = name;
            this.color = color;
            this.source = source;
        }
    }

    /** 聊天模组是否提供队伍查询入口。 */
    public static boolean available() {
        check();
        return teamAvailable;
    }

    private static synchronized void check() {
        if (checked) {
            return;
        }
        checked = true;
        try {
            Class<?> teamInfo = Class.forName(TEAM_INFO);
            mTeamOf = teamInfo.getMethod("of", EntityPlayerMP.class);
            Class<?> info = mTeamOf.getReturnType();
            fName = info.getField("name");
            fColor = info.getField("color");
            try {
                fSource = info.getField("source");
            } catch (Throwable ignored) {
                // 旧版本聊天模组没有来源字段
            }
            teamAvailable = true;
            HorizonModServer.LOG.info("已接上聊天模组的队伍查询（{}）", info.getName());
        } catch (Throwable t) {
            teamAvailable = false;
            HorizonModServer.LOG.info("未发现聊天模组的队伍查询，TAB 队伍名停用：{}", t.toString());
        }
        try {
            Class<?> voltage = Class.forName(VOLTAGE_INFO);
            mVoltageLabel = voltage.getMethod("label", UUID.class);
            mVoltageRefresh = voltage.getMethod("refresh", EntityPlayer.class);
        } catch (Throwable ignored) {
            // 聊天模组未提供电压：上报的电压段留空
        }
        try {
            mWorldName = Class.forName(CHAT_FORMAT).getMethod("worldName", EntityPlayerMP.class);
        } catch (Throwable ignored) {
            // 世界名仅用于诊断日志
        }
        try {
            // 契约 1.6.7 起的跨服公屏渲染桥：入参全部是字符串，返回聊天组件
            mRenderNodeMessage = Class.forName(CHAT_RELAY).getMethod("renderNodeMessage",
                    String.class, String.class, String.class, String.class, String.class,
                    String.class, String.class, String.class, String.class, String.class,
                    String.class);
        } catch (Throwable ignored) {
            // 旧版聊天模组没有该桥：远端消息继续用固定前缀的纯文本
        }
    }

    /** 玩家的队伍信息；没有队伍或聊天模组缺失时返回 null。 */
    public static Team team(EntityPlayerMP player) {
        check();
        if (!teamAvailable || player == null) {
            return null;
        }
        try {
            Object info = mTeamOf.invoke(null, player);
            if (info == null) {
                return null;
            }
            String name = read(fName, info);
            if (name.isEmpty()) {
                return null;
            }
            return new Team(name, read(fColor, info), fSource == null ? "" : read(fSource, info));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 电压档位标签；只读聊天模组缓存，可在任意线程调用。 */
    public static String voltage(UUID playerId) {
        check();
        if (mVoltageLabel == null || playerId == null) {
            return "";
        }
        try {
            Object label = mVoltageLabel.invoke(null, playerId);
            return label == null ? "" : String.valueOf(label);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 在主线程预先算好电压缓存，供上报线程读取。 */
    public static void primeVoltage(EntityPlayer player) {
        check();
        if (mVoltageRefresh == null || player == null) {
            return;
        }
        try {
            mVoltageRefresh.invoke(null, player);
        } catch (Throwable t) {
            if (VOLTAGE_WARNED.compareAndSet(false, true)) {
                HorizonModServer.LOG.warn("电压计算失败（{}）：TAB 电压段留空，"
                        + "后续同类失败不再记录", t.toString());
            }
        }
    }

    /** 玩家所在世界的显示名；聊天模组缺失时返回空串。 */
    public static String worldName(EntityPlayerMP player) {
        check();
        if (mWorldName == null || player == null) {
            return "";
        }
        try {
            Object name = mWorldName.invoke(null, player);
            return name == null ? "" : String.valueOf(name);
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 把一条跨服公屏消息交给聊天模组渲染：按来源服的样式表渲染并整条灰化。
     *
     * <p>参数与 {@code ChatRelay.renderNodeMessage} 一致；桥按入参组装组件，不读世界与玩家对象，
     * 因此可在任意线程调用。聊天模组未安装、版本不含该桥或渲染失败时返回 {@code null}，
     * 由调用方回退固定前缀的纯文本。
     *
     * @param senderName 发送者显示名，为空时桥不渲染
     * @param world      世界显示名
     * @param worldId    世界标识；节点平面不携带该键，传空串
     * @param worldDim   维度标识
     * @param voltage    电压档位文本
     * @param teamSource 队伍来源，仅随签名对齐
     * @param ruleName   来源服的规则名；节点平面不携带该键，传空串
     */
    public static net.minecraft.util.IChatComponent renderNodeMessage(String senderName, String text,
            String srv, String world, String worldId, String worldDim, String voltage,
            String team, String teamColor, String teamSource, String ruleName) {
        check();
        if (mRenderNodeMessage == null || senderName == null || senderName.isEmpty()) {
            return null;
        }
        try {
            Object line = mRenderNodeMessage.invoke(null, senderName, text, srv, world, worldId,
                    worldDim, voltage, team, teamColor, teamSource, ruleName);
            return line instanceof net.minecraft.util.IChatComponent
                    ? (net.minecraft.util.IChatComponent) line : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String read(Field field, Object target) {
        try {
            Object value = field.get(target);
            return value == null ? "" : String.valueOf(value);
        } catch (Throwable t) {
            return "";
        }
    }
}
