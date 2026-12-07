package com.dsmnh.mobile.modserver.tab;

import com.dsmnh.mobile.modserver.OfficialTeamSnapshot;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TAB 队伍表组装（纯逻辑）：官方队伍优先，缺少官方队伍时回落到聊天模组解析出的队伍。
 *
 * <p>值编码为 {@code 组名 + 制表符 + 颜色码 + 制表符 + 电压}，对应代理 {@code tab_teams}
 * 的取值格式；组名可含空格但不含制表符，缺失段留空串。
 * 电压独立于队伍：没有队伍但有电压的玩家同样上报。
 */
public final class TabTeamTable {

    /** 官方队伍没有颜色配置，统一按聊天模组的缺省青色显示。 */
    public static final String DEFAULT_COLOR = "b";
    /** 段分隔符，与代理侧的解析约定一致。 */
    public static final String SEP = "\t";

    /** 参与组装的一名在线玩家。 */
    public static final class Player {
        public final String uuid;
        public final String name;

        public Player(String uuid, String name) {
            this.uuid = uuid == null ? "" : uuid;
            this.name = name == null ? "" : name;
        }
    }

    private TabTeamTable() {
    }

    /**
     * 组装队伍表。
     *
     * @param players       在线玩家，顺序即输出顺序
     * @param officialTeams 官方队伍（官方不可用时传 null 或空表）
     * @param chatTeams     UUID 到 {@code 组名 + 制表符 + 颜色码} 的映射，无队伍不含该键
     * @param voltageLabels UUID 到电压标签的映射，无标签不含该键
     * @return 玩家名到上报取值的映射；无队伍且无电压的玩家不出现在结果里
     */
    public static Map<String, String> assemble(List<Player> players,
            List<OfficialTeamSnapshot.Team> officialTeams,
            Map<String, String> chatTeams,
            Map<String, String> voltageLabels) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (players == null) {
            return out;
        }
        Map<String, String> officialNames = officialNamesByUuid(officialTeams);
        for (Player player : players) {
            if (player.name.isEmpty()) {
                continue;
            }
            String teamName = officialNames.get(player.uuid);
            String color = "";
            if (teamName == null || teamName.isEmpty()) {
                teamName = "";
                String chat = chatTeams == null ? null : chatTeams.get(player.uuid);
                if (chat != null) {
                    int cut = chat.indexOf(SEP);
                    if (cut < 0) {
                        teamName = chat;
                    } else {
                        teamName = chat.substring(0, cut);
                        color = chat.substring(cut + SEP.length());
                    }
                }
            }
            if (!teamName.isEmpty() && color.isEmpty()) {
                color = DEFAULT_COLOR;
            }
            String voltage = "";
            if (voltageLabels != null) {
                String label = voltageLabels.get(player.uuid);
                voltage = label == null ? "" : label;
            }
            if (teamName.isEmpty() && voltage.isEmpty()) {
                continue;
            }
            out.put(player.name, teamName + SEP + color + SEP + voltage);
        }
        return out;
    }

    /** UUID 到官方队伍名：三集合（members/officers/owners）都算成员，按队伍顺序首次命中生效。 */
    private static Map<String, String> officialNamesByUuid(List<OfficialTeamSnapshot.Team> teams) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (teams == null) {
            return out;
        }
        for (OfficialTeamSnapshot.Team team : teams) {
            if (team == null || team.name == null || team.name.isEmpty()) {
                continue;
            }
            putIfAbsent(out, team.owners, team.name);
            putIfAbsent(out, team.officers, team.name);
            putIfAbsent(out, team.members, team.name);
        }
        return out;
    }

    private static void putIfAbsent(Map<String, String> target, List<String> ids, String teamName) {
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            if (id == null || id.isEmpty() || target.containsKey(id)) {
                continue;
            }
            target.put(id, teamName);
        }
    }
}
