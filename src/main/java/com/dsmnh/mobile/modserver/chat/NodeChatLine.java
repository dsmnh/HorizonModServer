package com.dsmnh.mobile.modserver.chat;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 节点平面跨服公屏的显示决策（纯逻辑，不依赖 Minecraft 类型，便于单测）。
 *
 * <p>节点的 {@code chat} 流下行事件只带正文、来源子服与队伍标签；契约 1.6.7 起还带
 * 世界显示名、维度与电压。事件里有发送者显示名（{@code fromName}）时把它交给聊天模组的
 * 渲染桥，按来源服的 {@code style.yml} 渲染并整条灰化，使其它子服的显示与本服一致；
 * 拿不到显示名、聊天模组未安装或渲染失败时回落固定前缀的纯文本 —— 渲染不可用不该让消息消失。
 *
 * <p>事件在节点的读线程回调，本类只做字段读取与组件组装，不做投递。
 */
public final class NodeChatLine {

    /** 队伍颜色缺省码，与聊天模组的缺省值一致。 */
    public static final String DEFAULT_TEAM_COLOR = "b";

    /**
     * 渲染桥钩子：返回渲染好的游戏内组件，不可用时返回 {@code null}。
     *
     * <p>参数与聊天模组 {@code ChatRelay.renderNodeMessage} 一一对应；节点平面不携带
     * 世界标识与规则名，由调用方按空串传入。
     */
    public interface Renderer {

        Object render(String senderName, String text, String srv, String world, String worldId,
                      String worldDim, String voltage, String team, String teamColor,
                      String teamSource, String ruleName);
    }

    /** 一条跨服公屏事件里与显示有关的字段；缺省一律空串。 */
    public static final class Fields {

        public final String fromName;
        public final String text;
        public final String srv;
        public final String team;
        public final String teamColor;
        public final String teamSource;
        public final String world;
        public final String dim;
        public final String voltage;

        private Fields(String fromName, String text, String srv, String team, String teamColor,
                       String teamSource, String world, String dim, String voltage) {
            this.fromName = fromName;
            this.text = text;
            this.srv = srv;
            this.team = team;
            this.teamColor = teamColor;
            this.teamSource = teamSource;
            this.world = world;
            this.dim = dim;
            this.voltage = voltage;
        }

        /** 从 {@code chat} 流事件里取字段；缺失的键按缺省值处理（旧后端不带新增字段）。 */
        public static Fields of(JsonNode event) {
            if (event == null) {
                return new Fields("", "", "", "", DEFAULT_TEAM_COLOR, "", "", "", "");
            }
            String color = event.path("teamColor").asText("");
            return new Fields(
                event.path("fromName").asText(""),
                event.path("text").asText(""),
                event.path("srv").asText(""),
                event.path("team").asText(""),
                color.isEmpty() ? DEFAULT_TEAM_COLOR : color,
                event.path("teamSource").asText(""),
                event.path("world").asText(""),
                event.path("dim").asText(""),
                event.path("voltage").asText(""));
        }
    }

    /** 显示决策的结果：渲染好的组件优先，为空时用兜底文本。 */
    public static final class Line {

        /** 渲染桥产出的组件；{@code null} 表示渲染不可用。 */
        public final Object rendered;
        private final String fallbackText;

        private Line(Object rendered, String fallbackText) {
            this.rendered = rendered;
            this.fallbackText = fallbackText;
        }

        /** 是否走了渲染桥。 */
        public boolean viaBridge() {
            return rendered != null;
        }

        /** 渲染不可用时的兜底文本：{@code [Horizon] [来源服] [队伍] 正文}。 */
        public String fallbackText() {
            return fallbackText;
        }
    }

    private NodeChatLine() {
    }

    /**
     * 决定这条事件怎么显示：优先渲染桥，不可用时回落兜底文本。
     *
     * @param fields   事件字段
     * @param renderer 渲染桥钩子；为 {@code null} 表示聊天模组未安装
     */
    public static Line compose(Fields fields, Renderer renderer) {
        Fields f = fields == null ? Fields.of(null) : fields;
        Object rendered = null;
        if (renderer != null && !f.fromName.isEmpty()) {
            try {
                rendered = renderer.render(f.fromName, f.text, f.srv, f.world, "", f.dim,
                    f.voltage, f.team, f.teamColor, f.teamSource, "");
            } catch (Throwable ignored) {
                // 渲染桥内部已按失败返回 null；这里再兜一层，避免异常打断广播
                rendered = null;
            }
        }
        return new Line(rendered, fallback(f));
    }

    /**
     * 兜底文本：{@code §b[Horizon]§r §7[来源服]§r §颜色[队伍]§r 正文}。
     *
     * <p>与 1.4.0 起的既有样式逐字一致，仅在渲染桥不可用时使用。
     */
    public static String fallback(Fields fields) {
        Fields f = fields == null ? Fields.of(null) : fields;
        String tag = f.team.isEmpty() ? "" : "§" + f.teamColor + "[" + f.team + "]§r ";
        return "§b[Horizon]§r " + (f.srv.isEmpty() ? "" : "§7[" + f.srv + "]§r ") + tag + f.text;
    }
}
