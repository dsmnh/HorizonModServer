package com.dsmnh.mobile.modserver;

import com.dsmnh.mobile.modserver.tab.TabTeamTable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TAB 队伍表组装：官方队伍优先、回落聊天模组，以及电压段与省略规则。 */
class TabTeamTableTest {

    @Test
    void officialTeamWinsOverChatTeam() {
        Map<String, String> chat = new HashMap<String, String>();
        chat.put("u-1", "Beta\td");
        Map<String, String> result = TabTeamTable.assemble(
                players("u-1"), official("Alpha", "u-1"), chat, null);
        assertEquals("Alpha\tb\t", result.get("u-1"));
    }

    @Test
    void chatTeamUsedWhenPlayerIsNotInOfficialTeam() {
        Map<String, String> chat = new HashMap<String, String>();
        chat.put("u-2", "Beta\td");
        Map<String, String> result = TabTeamTable.assemble(
                players("u-1", "u-2"), official("Alpha", "u-1"), chat, null);
        assertEquals("Alpha\tb\t", result.get("u-1"));
        assertEquals("Beta\td\t", result.get("u-2"));
    }

    @Test
    void officialUnavailableFallsBackToChatTeam() {
        Map<String, String> chat = new HashMap<String, String>();
        chat.put("u-1", "Beta\td");
        Map<String, String> result = TabTeamTable.assemble(players("u-1"), null, chat, null);
        assertEquals("Beta\td\t", result.get("u-1"));
    }

    @Test
    void overlappingRolesResolveOnceByTeamOrder() {
        List<OfficialTeamSnapshot.Team> official = Arrays.asList(
                new OfficialTeamSnapshot.Team("t-1", "Alpha", Collections.singletonList("u-1"),
                        Collections.<String>emptyList(), Collections.singletonList("u-1")),
                new OfficialTeamSnapshot.Team("t-2", "Zeta", Collections.<String>emptyList(),
                        Collections.<String>emptyList(), Collections.singletonList("u-1")));
        Map<String, String> result = TabTeamTable.assemble(players("u-1"), official, null, null);
        assertEquals(1, result.size());
        assertEquals("Alpha\tb\t", result.get("u-1"));
    }

    @Test
    void playerWithVoltageOnlyIsReported() {
        Map<String, String> voltage = new HashMap<String, String>();
        voltage.put("u-3", "HV");
        Map<String, String> result = TabTeamTable.assemble(players("u-3"), null, null, voltage);
        assertEquals("\t\tHV", result.get("u-3"));
    }

    @Test
    void playerWithoutTeamAndVoltageIsOmittedAndValuesKeepThreeSegments() {
        Map<String, String> chat = new HashMap<String, String>();
        chat.put("u-1", "Beta\td");
        Map<String, String> result = TabTeamTable.assemble(
                players("u-1", "u-4"), null, chat, null);
        assertFalse(result.containsKey("u-4"));
        assertTrue(result.get("u-1").split("\\t", -1).length == 3);
    }

    private static List<TabTeamTable.Player> players(String... uuids) {
        List<TabTeamTable.Player> out = new ArrayList<TabTeamTable.Player>();
        for (String uuid : uuids) {
            out.add(new TabTeamTable.Player(uuid, uuid));
        }
        return out;
    }

    private static List<OfficialTeamSnapshot.Team> official(String teamName, String uuid) {
        return Collections.singletonList(new OfficialTeamSnapshot.Team("t-1", teamName,
                Collections.<String>emptyList(), Collections.<String>emptyList(),
                Collections.singletonList(uuid)));
    }
}
