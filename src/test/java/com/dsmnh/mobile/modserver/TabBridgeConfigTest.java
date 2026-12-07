package com.dsmnh.mobile.modserver;

import com.dsmnh.mobile.modserver.bridge.BridgeConfig;
import com.dsmnh.mobile.modserver.tab.TabConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 代理桥与 TAB 上报配置：缺省值与非法值收敛。 */
class TabBridgeConfigTest {

    @Test
    void bridgeDefaultsAreDisabledAndPairedWithHorizonBridge() {
        BridgeConfig cfg = BridgeConfig.defaults();
        assertFalse(cfg.enabled);
        assertEquals(BridgeConfig.DEFAULT_HOST, cfg.host);
        assertEquals(44445, cfg.port);
        assertEquals("horizon-bridge", cfg.secret);
    }

    @Test
    void bridgeCollapsesInvalidValues() {
        BridgeConfig blank = BridgeConfig.of(true, "  ", 0, null);
        assertEquals("127.0.0.1", blank.host);
        assertEquals(44445, blank.port);
        assertEquals("horizon-bridge", blank.secret);
        assertEquals(44445, BridgeConfig.of(true, "10.0.0.2", 70000, "s").port);
        assertEquals(44445, BridgeConfig.of(true, "10.0.0.2", -1, "s").port);
        BridgeConfig kept = BridgeConfig.of(true, "10.0.0.2", 12345, "s");
        assertEquals("10.0.0.2", kept.host);
        assertEquals(12345, kept.port);
        assertEquals("s", kept.secret);
        assertTrue(kept.enabled);
    }

    @Test
    void tabDefaultsAreEnabledWithMinuteInterval() {
        TabConfig cfg = TabConfig.defaults();
        assertTrue(cfg.enabled);
        assertEquals(1200, cfg.intervalTicks);
        assertTrue(cfg.voltage);
    }

    @Test
    void tabCollapsesNonPositiveInterval() {
        assertEquals(1200, TabConfig.of(true, 0, true).intervalTicks);
        assertEquals(1200, TabConfig.of(true, -5, true).intervalTicks);
        TabConfig kept = TabConfig.of(false, 200, false);
        assertEquals(200, kept.intervalTicks);
        assertFalse(kept.enabled);
        assertFalse(kept.voltage);
    }
}
