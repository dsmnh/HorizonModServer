package com.dsmnh.mobile.modserver;

import com.dsmnh.mobile.modserver.tab.SuTabReporter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TAB 上报调度：首帧完整上报、指纹去重、强制重发与两条上报的独立性。 */
class SuTabReporterTest {

    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    @Test
    void startReportsTextAndTeams() {
        FakeSource source = new FakeSource();
        source.text = new String[] {"header", "footer"};
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        reporter(source, bridge).start();

        assertEquals(1, bridge.texts.size());
        assertEquals("header|footer", bridge.texts.get(0));
        assertEquals(1, bridge.tables.size());
        assertEquals("Alpha\tb\t", bridge.tables.get(0).get("Huaxi"));
    }

    @Test
    void dedupeSkipsUnchangedContent() {
        FakeSource source = new FakeSource();
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        SuTabReporter reporter = reporter(source, bridge);
        reporter.start();
        reporter.onPlayerLeft();

        assertEquals(1, bridge.texts.size());
        assertEquals(1, bridge.tables.size());
    }

    @Test
    void forcedReportResendsUnchangedContent() {
        FakeSource source = new FakeSource();
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        SuTabReporter reporter = reporter(source, bridge);
        reporter.start();
        reporter.reportNow();

        assertEquals(2, bridge.texts.size());
        assertEquals(2, bridge.tables.size());
    }

    @Test
    void changedContentIsReportedAgain() {
        FakeSource source = new FakeSource();
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        SuTabReporter reporter = reporter(source, bridge);
        reporter.start();
        source.table = table("Huaxi", "Beta\td\t");
        reporter.onPlayerLeft();

        assertEquals(2, bridge.tables.size());
        assertEquals("Beta\td\t", bridge.tables.get(1).get("Huaxi"));
    }

    @Test
    void missingTabTextOnlySkipsText() {
        FakeSource source = new FakeSource();
        source.text = null;
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        reporter(source, bridge).start();

        assertTrue(bridge.texts.isEmpty());
        assertEquals(1, bridge.tables.size());
    }

    @Test
    void missingTeamsSkipsThisRoundAndKeepsFingerprint() {
        FakeSource source = new FakeSource();
        source.table = table("Huaxi", "Alpha\tb\t");
        FakeBridge bridge = new FakeBridge();
        SuTabReporter reporter = reporter(source, bridge);
        reporter.start();

        source.tableMissing = true;
        reporter.onPlayerLeft();
        assertEquals(1, bridge.tables.size());

        source.tableMissing = false;
        reporter.onPlayerLeft();
        assertEquals(1, bridge.tables.size(), "指纹保留时相同内容不应重发");
    }

    private static SuTabReporter reporter(SuTabReporter.Source source, SuTabReporter.Bridge bridge) {
        return new SuTabReporter(source, bridge, DIRECT, 1200, true);
    }

    private static Map<String, String> table(String name, String value) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        out.put(name, value);
        return out;
    }

    private static final class FakeSource implements SuTabReporter.Source {
        String[] text = new String[] {"header", "footer"};
        Map<String, String> table;
        boolean tableMissing;

        @Override
        public String[] tabText() {
            return text;
        }

        @Override
        public Map<String, String> teams() {
            return tableMissing ? null : table;
        }
    }

    private static final class FakeBridge implements SuTabReporter.Bridge {
        final List<String> texts = new ArrayList<String>();
        final List<Map<String, String>> tables = new ArrayList<Map<String, String>>();

        @Override
        public boolean pushTabSource(String header, String footer) {
            texts.add(header + "|" + footer);
            return true;
        }

        @Override
        public boolean pushTeams(Map<String, String> teams) {
            tables.add(teams);
            return true;
        }
    }
}
