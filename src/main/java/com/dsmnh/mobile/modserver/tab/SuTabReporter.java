package com.dsmnh.mobile.modserver.tab;

import com.dsmnh.mobile.modserver.HorizonModServer;
import com.dsmnh.mobile.modserver.MainThreadQueue;
import com.dsmnh.mobile.modserver.TeamMode;
import com.dsmnh.mobile.modserver.bridge.BridgeConfig;
import com.dsmnh.mobile.modserver.bridge.ProxyBridge;
import com.dsmnh.mobile.modserver.compat.ChatCompat;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TAB 上报调度：内容指纹驱动的文案与队伍表上报，以及电压缓存的主线程预热。
 *
 * <p>采集在主线程（经 {@link MainThreadQueue} 投递），发送在后台执行器；
 * 文案与队伍表两条上报彼此独立，未安装 ServerUtilities 只影响文案。
 */
public final class SuTabReporter {

    /** 数据采集入口，约定只在服务器主线程调用。 */
    public interface Source {
        /** {@code {header, footer}}；未安装 ServerUtilities 返回 null。 */
        String[] tabText();

        /** 玩家名到上报取值的映射；取不到玩家列表返回 null。 */
        Map<String, String> teams();
    }

    /** 上报通道，约定在后台线程调用。 */
    public interface Bridge {
        boolean pushTabSource(String header, String footer);

        boolean pushTeams(Map<String, String> teams);
    }

    /** 电压缓存刷新间隔：5 秒。任务库查询在主线程，间隔过短会占用 tick 预算。 */
    private static final int VOLTAGE_REFRESH_TICKS = 20 * 5;

    private final Source source;
    private final Bridge bridge;
    private final Executor dispatch;
    private final ExecutorService ownedDispatch;
    private final MainThreadQueue queue;
    private final int intervalTicks;
    private final boolean voltageReporting;

    private final AtomicBoolean textLogged = new AtomicBoolean();
    private final AtomicBoolean teamsLogged = new AtomicBoolean();

    private volatile boolean running;
    private volatile String lastHeader;
    private volatile String lastFooter;
    private volatile String lastTeams;

    /** 只在主线程累加，无需同步。 */
    private int tickCounter;
    private int voltageTicks;

    /** 单元测试与内联调用使用：不投递主线程队列，不持有执行器。 */
    public SuTabReporter(Source source, Bridge bridge, Executor dispatch,
            int intervalTicks, boolean voltageReporting) {
        this(source, bridge, dispatch, null, intervalTicks, voltageReporting);
    }

    private SuTabReporter(Source source, Bridge bridge, Executor dispatch, ExecutorService ownedDispatch,
            int intervalTicks, boolean voltageReporting) {
        this.source = source;
        this.bridge = bridge;
        this.dispatch = dispatch;
        this.ownedDispatch = ownedDispatch;
        this.queue = null;
        this.intervalTicks = intervalTicks < 1 ? TabConfig.DEFAULT_INTERVAL_TICKS : intervalTicks;
        this.voltageReporting = voltageReporting;
    }

    private SuTabReporter(Source source, Bridge bridge, ExecutorService dispatch, MainThreadQueue queue,
            int intervalTicks, boolean voltageReporting) {
        this.source = source;
        this.bridge = bridge;
        this.dispatch = dispatch;
        this.ownedDispatch = dispatch;
        this.queue = queue;
        this.intervalTicks = intervalTicks < 1 ? TabConfig.DEFAULT_INTERVAL_TICKS : intervalTicks;
        this.voltageReporting = voltageReporting;
    }

    /**
     * 生产装配：采集器读本服数据，上报通道走代理桥，发送用单线程守护执行器。
     * 调用方负责注册本实例到事件总线。
     */
    public static SuTabReporter mount(BridgeConfig bridgeCfg, TabConfig tabCfg,
            TeamMode.Mode mode, MainThreadQueue queue) {
        final ServerTabSource source = new ServerTabSource(mode, tabCfg.voltage);
        Bridge bridge = new Bridge() {
            @Override
            public boolean pushTabSource(String header, String footer) {
                return ProxyBridge.pushTabSource(bridgeCfg, "", source.serverPort(), header, footer);
            }

            @Override
            public boolean pushTeams(Map<String, String> teams) {
                return ProxyBridge.pushTeams(bridgeCfg, "", source.serverPort(), teams);
            }
        };
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "dsmnhmobile-tab");
            thread.setDaemon(true);
            return thread;
        });
        return new SuTabReporter(source, bridge, executor, queue, tabCfg.intervalTicks, tabCfg.voltage);
    }

    /** 服务端启动：清指纹、预热电压并立即完整上报一次。 */
    public synchronized void start() {
        running = true;
        lastHeader = null;
        lastFooter = null;
        lastTeams = null;
        tickCounter = 0;
        voltageTicks = 0;
        primeVoltages();
        requestReport(false);
    }

    /** 服务端停止：置停并关闭发送执行器，不再产生连接。 */
    public synchronized void stop() {
        running = false;
        if (ownedDispatch != null) {
            ownedDispatch.shutdownNow();
        }
    }

    /** 玩家登录：先预热该玩家的电压缓存，再强制上报一次。 */
    public void onPlayerJoined(EntityPlayer player) {
        if (voltageReporting) {
            ChatCompat.primeVoltage(player);
        }
        requestReport(true);
    }

    /** 玩家离线：立即重报，让代理把该玩家从 TAB 中移除。 */
    public void onPlayerLeft() {
        requestReport(true);
    }

    /**
     * 周期任务：每 5 秒预热在线玩家电压，每 {@code intervalTicks} 无条件下发一次，
     * 覆盖代理重启后缓存丢失的情况。
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !running) {
            return;
        }
        if (voltageReporting && ++voltageTicks >= VOLTAGE_REFRESH_TICKS) {
            voltageTicks = 0;
            primeVoltages();
        }
        if (++tickCounter < intervalTicks) {
            return;
        }
        tickCounter = 0;
        requestReport(false);
    }

    /** 立刻触发一次不等待周期长度的上报；供服务启动与诊断使用。 */
    public void reportNow() {
        requestReport(false);
    }

    /**
     * 采集与派发：采集必须回主线程，比对指纹后只在内容变化（或强制）时派发。
     *
     * @param dedupe true 表示内容未变即不发，false 表示无条件重发
     */
    private void requestReport(final boolean dedupe) {
        Runnable task = new Runnable() {
            @Override
            public void run() {
                collectAndDispatch(dedupe);
            }
        };
        if (queue == null) {
            task.run();
        } else {
            queue.enqueue(task);
        }
    }

    private void collectAndDispatch(boolean dedupe) {
        String[] tab = source.tabText();
        Map<String, String> teams = source.teams();
        boolean sendText = false;
        boolean sendTeams = false;
        String header = null;
        String footer = null;
        String fingerprint = null;
        if (tab != null) {
            header = tab[0] == null ? "" : tab[0];
            footer = tab[1] == null ? "" : tab[1];
            sendText = !dedupe || !header.equals(lastHeader) || !footer.equals(lastFooter);
        }
        if (teams != null) {
            fingerprint = teams.toString();
            sendTeams = !dedupe || !fingerprint.equals(lastTeams);
        }
        if (!sendText && !sendTeams) {
            return;
        }
        final boolean withText = sendText;
        final boolean withTeams = sendTeams;
        final String h = header;
        final String f = footer;
        final String print = fingerprint;
        final Map<String, String> table = teams;
        dispatch.execute(new Runnable() {
            @Override
            public void run() {
                deliver(withText, withTeams, h, f, print, table);
            }
        });
    }

    private void deliver(boolean withText, boolean withTeams,
            String header, String footer, String fingerprint, Map<String, String> teams) {
        if (withText && bridge.pushTabSource(header, footer)) {
            lastHeader = header;
            lastFooter = footer;
            if (textLogged.compareAndSet(false, true)) {
                HorizonModServer.LOG.info("已把 ServerUtilities 的 TAB 文案上报给代理"
                        + "（页眉 {} 字符，页脚 {} 字符）", header.length(), footer.length());
            }
        }
        if (withTeams && bridge.pushTeams(teams)) {
            lastTeams = fingerprint;
            if (teamsLogged.compareAndSet(false, true)) {
                HorizonModServer.LOG.info("已把 TAB 队伍表上报给代理（{} 名玩家）", teams.size());
            }
        }
    }

    private void primeVoltages() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }
        for (Object o : new ArrayList<Object>(server.getConfigurationManager().playerEntityList)) {
            if (o instanceof EntityPlayerMP) {
                ChatCompat.primeVoltage((EntityPlayerMP) o);
            }
        }
    }
}
