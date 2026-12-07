package com.dsmnh.mobile.modserver.tab;

import com.dsmnh.mobile.modserver.HorizonModServer;
import com.dsmnh.mobile.modserver.OfficialTeamAdapter;
import com.dsmnh.mobile.modserver.OfficialTeamSnapshot;
import com.dsmnh.mobile.modserver.TeamMode;
import com.dsmnh.mobile.modserver.compat.ChatCompat;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TAB 上报数据采集（服务器主线程）。
 *
 * <p>官方模式且 GTNHLib 可用时，队伍名取官方队伍（{@link OfficialTeamAdapter}）；
 * 其余情况由聊天模组按下「官方优先、回落 ServerUtilities」解析，取到的是 SU scoreboard
 * 的队伍名与颜色。电压只读聊天模组缓存，缓存由 {@link SuTabReporter} 在主线程预热。
 */
public final class ServerTabSource implements SuTabReporter.Source {

    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    private final TeamMode.Mode mode;
    private final boolean voltage;

    public ServerTabSource(TeamMode.Mode mode, boolean voltage) {
        this.mode = mode;
        this.voltage = voltage;
    }

    @Override
    public String[] tabText() {
        return SuTabText.read();
    }

    @Override
    public Map<String, String> teams() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return null;
        }
        try {
            List<Object> online = new ArrayList<Object>(
                    server.getConfigurationManager().playerEntityList);
            List<TabTeamTable.Player> players = new ArrayList<TabTeamTable.Player>(online.size());
            Map<String, String> chatTeams = new HashMap<String, String>();
            Map<String, String> voltageLabels = new HashMap<String, String>();
            for (Object o : online) {
                if (!(o instanceof EntityPlayerMP)) {
                    continue;
                }
                EntityPlayerMP player = (EntityPlayerMP) o;
                String uuid = player.getUniqueID().toString();
                players.add(new TabTeamTable.Player(uuid, player.getCommandSenderName()));
                ChatCompat.Team team = ChatCompat.team(player);
                if (team != null && !team.name.isEmpty()) {
                    chatTeams.put(uuid, team.name + TabTeamTable.SEP + team.color);
                }
                if (voltage) {
                    String label = ChatCompat.voltage(player.getUniqueID());
                    if (label != null && !label.isEmpty()) {
                        voltageLabels.put(uuid, label);
                    }
                }
            }
            List<OfficialTeamSnapshot.Team> official = null;
            if (mode == TeamMode.Mode.OFFICIAL && OfficialTeamAdapter.available()) {
                official = OfficialTeamAdapter.collect();
            }
            return TabTeamTable.assemble(players, official, chatTeams, voltageLabels);
        } catch (Throwable t) {
            if (FAILURE_LOGGED.compareAndSet(false, true)) {
                HorizonModServer.LOG.warn("TAB 队伍表采集失败（{}），本次跳过上报；"
                        + "后续同类失败不再记录", t.toString());
            }
            return null;
        }
    }

    /** 本服监听端口，供代理按端口反查子服名；取不到返回 0。 */
    public int serverPort() {
        try {
            MinecraftServer server = MinecraftServer.getServer();
            return server == null ? 0 : server.getServerPort();
        } catch (Throwable t) {
            return 0;
        }
    }
}
