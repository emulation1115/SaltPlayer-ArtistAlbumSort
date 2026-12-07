package spw.artistalbum;

import com.xuncorp.spw.workshop.api.WorkshopApi;
import com.xuncorp.spw.workshop.api.hook.HookHandle;
import com.xuncorp.spw.workshop.api.hook.HookRegistrar;

import java.util.ArrayList;
import java.util.List;

/** Locates the app's section-sorting function and installs the hooks. */
final class HookInstaller {
    private final List<HookHandle> handles = new ArrayList<>();
    /** 递增的启用批次号：后台扫描线程带着启动时的批次号回装，防止停用/重启后装到旧批次。 */
    private int session;
    /** 插件是否已被 stop()：为 true 时任何（含后台扫描）安装都必须跳过。 */
    private boolean stopped;

    /**
     * 标记一次新的启用：清除停止标志并返回本次启用的批次号。
     *
     * <p>插件 stop() 后再次 start() 会得到新的批次号，此前遗留的后台扫描线程因批次号
     * 不匹配而自动作废，避免停止标志永久卡死，也避免旧线程重复安装 Hook。</p>
     */
    synchronized int beginSession() {
        stopped = false;
        return ++session;
    }

    /** 当前启用批次是否仍然有效（插件未停用且批次号未被新的启动取代）。 */
    synchronized boolean isActive(int token) {
        return !stopped && token == session;
    }

    synchronized void install(String pluginPath) throws Exception {
        Target target = TargetResolver.resolve(pluginPath);
        if (target == null) {
            throw new IllegalStateException("target class not found");
        }
        installLocked(target);
    }

    /**
     * 在指定批次仍有效时同步安装 Hook（后台扫描完成后的回装入口）。
     *
     * @return {@code true} 表示已安装；{@code false} 表示插件在扫描期间已停用，或本次
     *         启动已被新的启动取代，调用方应丢弃该扫描结果
     */
    synchronized boolean installIfActive(int token, Target target) throws Exception {
        if (target == null) {
            throw new IllegalStateException("target class not found");
        }
        if (!isActive(token)) {
            Log.i("plugin stopped or restarted, skip hook install for session " + token);
            return false;
        }
        installLocked(target);
        return true;
    }

    /** 已定位到目标类后安装 Hook；无方法可挂或注册失败时抛异常，由调用方记录并提示。 */
    private void installLocked(Target target) throws Exception {
        Log.i("installing on " + target.className + " methods=" + target.methods.keySet());
        HookRegistrar registrar = WorkshopApi.hookRegistrar();
        for (var entry : target.methods.entrySet()) {
            String method = entry.getKey();
            HookHandle handle = registrar.hookMethod(target.className, method, entry.getValue(), new SortHook(method));
            handles.add(handle);
            Log.i("hooked " + target.className + "#" + method + entry.getValue());
        }
        if (handles.isEmpty()) {
            throw new IllegalStateException("no method hooked");
        }
    }

    synchronized void uninstall() {
        stopped = true;
        for (HookHandle handle : handles) {
            try {
                handle.unhook();
            } catch (Throwable t) {
                Log.e("unhook failed", t);
            }
        }
        handles.clear();
    }
}
