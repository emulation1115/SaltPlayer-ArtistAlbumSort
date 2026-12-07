package spw.artistalbum;

import com.xuncorp.spw.workshop.api.PluginContext;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.spw.workshop.api.WorkshopApi;

import java.awt.Desktop;
import java.io.File;

/**
 * "艺术家 + 专辑" 排序插件。
 *
 * 只挂接（hook）应用内部的排序函数，不修改任何应用文件；应用更新后由
 * {@link TargetFinder} 重新定位目标类，插件自身无需改动。
 *
 * <p>启动时先走快速路径（{@code target.cache} / 当前版本已知类名）。命中则同步安装，
 * 宿主启动几乎无额外耗时；未命中（通常是大版本更新）才用后台守护线程做完整字节码扫描，
 * 避免在宿主启动线程里同步扫 111 MB 归档造成卡顿。</p>
 *
 * <p>设置项见包内 {@code preference_config.json}，由宿主「模组管理 → 设置」渲染。</p>
 */
public final class MainPlugin extends SpwPlugin {
    private final HookInstaller installer = new HookInstaller();
    /** 后台扫描线程，仅用于避免重复启动多次完整扫描。 */
    private volatile Thread scanThread;
    /** scanThread 对应的启用批次：插件重新 start() 后允许为新的批次再扫一次。 */
    private volatile int scanToken;

    public MainPlugin(PluginContext pluginContext) {
        super(pluginContext);
    }

    @Override
    public void start() {
        try {
            Log.init(getPluginContext().getPluginPath());
        } catch (Throwable ignored) {
        }
        String pluginPath = getPluginContext().getPluginPath();
        Log.i("plugin start, spw=" + getPluginContext().getSpwVersion()
                + " path=" + pluginPath);
        Settings.init();
        int token = installer.beginSession();
        try {
            Target fast = TargetResolver.tryFastResolve(pluginPath);
            if (fast != null) {
                // 快速路径命中：保持同步安装，宿主启动后排序立即生效。
                if (installer.installIfActive(token, fast)) {
                    toast(Settings.enabled()
                            ? "艺术家 + 专辑排序已启用"
                            : "艺术家 + 专辑排序已加载（当前关闭）", false);
                }
                return;
            }
        } catch (Throwable t) {
            Log.e("fast install failed", t);
            toast("艺术家 + 专辑排序启用失败，详见插件日志", true);
            return;
        }
        // 快速路径未命中（大版本更新且无缓存）：交给后台守护线程，避免阻塞宿主启动。
        startBackgroundScan(pluginPath, token);
    }

    /** 后台守护线程：完整字节码扫描 + 安装 Hook + 写 target.cache + 提示成功/失败。 */
    private synchronized void startBackgroundScan(String pluginPath, int token) {
        Thread running = scanThread;
        if (running != null && running.isAlive() && scanToken == token) {
            Log.i("background scan already running, skip duplicate");
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                Log.i("background scan started");
                // resolve() 成功时会顺带写入 target.cache，下次启动即可走快速路径。
                Target target = TargetResolver.resolve(pluginPath);
                if (target == null) {
                    Log.e("background scan: target class not found", null);
                    if (installer.isActive(token)) {
                        toast("艺术家 + 专辑排序启用失败，详见插件日志", true);
                    }
                    return;
                }
                if (installer.installIfActive(token, target)) {
                    Log.i("background scan installed hooks");
                    toast(Settings.enabled()
                            ? "艺术家 + 专辑排序已启用"
                            : "艺术家 + 专辑排序已加载（当前关闭）", false);
                }
            } catch (Throwable t) {
                Log.e("background scan failed", t);
                if (installer.isActive(token)) {
                    toast("艺术家 + 专辑排序启用失败，详见插件日志", true);
                }
            }
        }, "artistalbum-scan");
        thread.setDaemon(true);
        scanThread = thread;
        scanToken = token;
        thread.start();
    }

    @Override
    public void stop() {
        Log.i("plugin stop");
        // 置停止标志：若后台扫描此时尚未完成，完成后不会再安装 Hook。
        installer.uninstall();
    }

    /** Preference button "打开日志": reveals the plugin folder in Explorer. */
    public static void openLog() {
        try {
            File found = Log.fileOrDirectory();
            if (found == null) {
                toast("插件目录不可用", true);
                return;
            }
            File folder = found.isDirectory() ? found : found.getParentFile();
            Desktop.getDesktop().open(folder);
        } catch (Throwable t) {
            Log.e("open log failed", t);
            toast("无法打开日志目录：" + Log.path(), true);
        }
    }

    /** Preference button "恢复默认设置". */
    public static void resetDefaults() {
        Settings.resetDefaults();
        toast("已恢复默认设置，重新选择排序或重进曲库页后生效", false);
    }

    private static void toast(String msg, boolean error) {
        try {
            WorkshopApi.ui().toast(msg, error
                    ? WorkshopApi.Ui.ToastType.Error
                    : WorkshopApi.Ui.ToastType.Success);
        } catch (Throwable ignored) {
        }
    }
}
