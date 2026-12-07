package com.dsmnh.mobile.modserver;

import com.dsmnh.mobile.modserver.chat.NodeChatLine;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 跨服公屏的显示决策：渲染桥优先，不可用时回落固定前缀的纯文本。 */
class NodeChatLineTest {

    /** 记录调用参数的渲染桥钩子。 */
    private static final class Recording implements NodeChatLine.Renderer {

        final List<String[]> calls = new ArrayList<String[]>();
        Object result;

        Recording(Object result) {
            this.result = result;
        }

        @Override
        public Object render(String senderName, String text, String srv, String world, String worldId,
                             String worldDim, String voltage, String team, String teamColor,
                             String teamSource, String ruleName) {
            calls.add(new String[] { senderName, text, srv, world, worldId, worldDim, voltage,
                    team, teamColor, teamSource, ruleName });
            return result;
        }
    }

    @Test
    void missingFieldsFallBackToPlainPrefix() {
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("text", "只有正文");

        NodeChatLine.Fields fields = NodeChatLine.Fields.of(event);
        assertEquals("", fields.fromName);
        assertEquals("", fields.srv);
        assertEquals(NodeChatLine.DEFAULT_TEAM_COLOR, fields.teamColor);
        assertEquals("§b[Horizon]§r 只有正文", NodeChatLine.fallback(fields));

        NodeChatLine.Line line = NodeChatLine.compose(fields, new Recording("组件"));
        assertFalse(line.viaBridge(), "没有发送者显示名时不走渲染桥");
        assertEquals("§b[Horizon]§r 只有正文", line.fallbackText());
    }

    @Test
    void fallbackKeepsServerAndTeamTags() {
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("text", "正文");
        event.put("srv", "测试一服");
        event.put("team", "TeamApp01");
        event.put("teamColor", "9");

        assertEquals("§b[Horizon]§r §7[测试一服]§r §9[TeamApp01]§r 正文",
                NodeChatLine.fallback(NodeChatLine.Fields.of(event)));

        event.put("team", "");
        assertEquals("§b[Horizon]§r §7[测试一服]§r 正文",
                NodeChatLine.fallback(NodeChatLine.Fields.of(event)));
    }

    @Test
    void completeEventCallsBridgeWithEveryField() {
        Recording bridge = new Recording("渲染好的组件");
        NodeChatLine.Line line = NodeChatLine.compose(fullEvent(), bridge);

        assertEquals(1, bridge.calls.size());
        String[] args = bridge.calls.get(0);
        assertEquals("Bot_1", args[0], "发送者显示名");
        assertEquals("跨服正文", args[1], "正文");
        assertEquals("测试一服", args[2], "来源子服");
        assertEquals("华溪主城", args[3], "世界显示名");
        assertEquals("", args[4], "节点平面不携带世界标识");
        assertEquals("-1", args[5], "维度");
        assertEquals("&eHV", args[6], "电压档位");
        assertEquals("TeamApp01", args[7], "队伍名");
        assertEquals("9", args[8], "队伍色");
        assertEquals("official", args[9], "队伍来源");
        assertEquals("", args[10], "节点平面不携带规则名");
        assertTrue(line.viaBridge());
        assertSame(bridge.result, line.rendered, "桥的组件原样下发");
    }

    @Test
    void bridgeFailureFallsBackToPlainPrefix() {
        // 桥按设计在渲染不可用时返回 null
        NodeChatLine.Line nulled = NodeChatLine.compose(fullEvent(), new Recording(null));
        assertFalse(nulled.viaBridge());
        assertEquals("§b[Horizon]§r §7[测试一服]§r §9[TeamApp01]§r 跨服正文", nulled.fallbackText());

        // 桥自身抛异常时同样回落到纯文本，消息不能丢
        NodeChatLine.Renderer throwing = new NodeChatLine.Renderer() {
            @Override
            public Object render(String senderName, String text, String srv, String world,
                                 String worldId, String worldDim, String voltage, String team,
                                 String teamColor, String teamSource, String ruleName) {
                throw new IllegalStateException("渲染失败");
            }
        };
        NodeChatLine.Line broken = NodeChatLine.compose(fullEvent(), throwing);
        assertFalse(broken.viaBridge());
        assertEquals("§b[Horizon]§r §7[测试一服]§r §9[TeamApp01]§r 跨服正文", broken.fallbackText());
    }

    @Test
    void missingRendererOrEventIsHandled() {
        NodeChatLine.Line noBridge = NodeChatLine.compose(fullEvent(), null);
        assertFalse(noBridge.viaBridge(), "聊天模组未安装时只走兜底");

        NodeChatLine.Line noEvent = NodeChatLine.compose(null, new Recording("组件"));
        assertFalse(noEvent.viaBridge());
        assertEquals("§b[Horizon]§r ", noEvent.fallbackText());
        assertEquals("", NodeChatLine.Fields.of(null).world, "事件为空时字段一律空串");
    }

    @Test
    void renderFieldsDoNotDependOnTeamTail() {
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("fromName", "Bot_1");
        event.put("text", "正文");
        event.put("world", "华溪主城");
        event.put("dim", "0");

        Recording bridge = new Recording("组件");
        NodeChatLine.Line line = NodeChatLine.compose(NodeChatLine.Fields.of(event), bridge);
        assertTrue(line.viaBridge(), "没有队伍与电压也走渲染桥");
        String[] args = bridge.calls.get(0);
        assertEquals("华溪主城", args[3]);
        assertEquals("0", args[5]);
        assertEquals("", args[6], "电压缺省为空串，由样式表整行跳过");
        assertEquals("", args[7], "队伍缺省为空串");
    }

    private static NodeChatLine.Fields fullEvent() {
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("k", "msg");
        event.put("from", "uuid-二服");
        event.put("fromName", "Bot_1");
        event.put("text", "跨服正文");
        event.put("ts", 1700000000L);
        event.put("srv", "测试一服");
        event.put("team", "TeamApp01");
        event.put("teamColor", "9");
        event.put("teamSource", "official");
        event.put("world", "华溪主城");
        event.put("dim", "-1");
        event.put("voltage", "&eHV");
        return NodeChatLine.Fields.of((JsonNode) event);
    }
}
