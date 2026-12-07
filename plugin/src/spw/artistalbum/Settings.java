package spw.artistalbum;

import com.xuncorp.spw.workshop.api.WorkshopApi;
import com.xuncorp.spw.workshop.api.config.ConfigHelper;
import com.xuncorp.spw.workshop.api.config.ConfigManager;

import java.util.function.Consumer;

/**
 * Plugin settings, backed by {@code config.json} and edited through the host's
 * preference page ({@code preference_config.json} in the package root). Keys are
 * part of the public configuration and must stay stable.
 *
 * <p>Every accessor falls back to the built-in default when the config service is
 * unavailable, so a broken config can never disable or crash the sorter.</p>
 */
final class Settings {
    static final String MODE_YEAR_THEN_NAME = "year_then_name";
    static final String MODE_NAME_THEN_YEAR = "name_then_year";
    static final String MODE_NAME_ONLY = "name_only";

    private static final String KEY_ENABLED = "sort.enabled";
    private static final String KEY_MODE = "sort.mode";
    private static final String KEY_YEAR_DESC = "sort.year_desc";
    private static final String KEY_UNKNOWN_LAST = "sort.unknown_year_last";
    private static final String KEY_TRACK_ORDER = "sort.track_order";

    /** 宿主没有刷新曲库界面的接口，修改选项后提示用户如何让新设置生效。 */
    private static final String TOAST_CHANGED = "设置已更新，重新选择排序或重进曲库页后生效";

    private static volatile ConfigHelper helper;
    private static volatile boolean enabled = true;
    private static volatile String mode = MODE_YEAR_THEN_NAME;
    private static volatile boolean yearDesc;
    private static volatile boolean unknownYearLast = true;
    private static volatile String trackOrder = Order.TRACK_NUMBER;

    /** 监听器只注册一次，避免宿主每次 start() 重复挂载。 */
    private static volatile boolean listenerRegistered;
    /** 首次 init() 读取配置期间不提示。 */
    private static volatile boolean loading;
    /** resetDefaults() 内部（含它触发的保存回调）不提示，由按钮自己提示恢复结果。 */
    private static volatile boolean resetting;

    private static final Consumer<ConfigHelper> CONFIG_LISTENER = Settings::onConfigChanged;

    private Settings() {
    }

    static void init() {
        try {
            loading = true;
            try {
                ConfigManager manager = WorkshopApi.manager().createConfigManager();
                helper = manager.getConfig();
                registerListener(manager);
                refresh();
            } finally {
                loading = false;
            }
            Log.i("config ready at " + helper.getConfigPath()
                    + " enabled=" + enabled + " mode=" + mode
                    + " yearDesc=" + yearDesc + " unknownYearLast=" + unknownYearLast
                    + " trackOrder=" + trackOrder);
        } catch (Throwable t) {
            Log.e("config service unavailable, using defaults", t);
        }
    }

    private static void registerListener(ConfigManager manager) {
        if (listenerRegistered) return;
        try {
            manager.addConfigChangeListener(CONFIG_LISTENER);
            listenerRegistered = true;
            Log.i("config change listener registered");
        } catch (Throwable t) {
            Log.e("config change listener registration failed", t);
        }
    }

    /**
     * 宿主设置页保存配置后的回调。
     *
     * <p>只有配置值相比上一次确实发生变化、且不是首次加载或恢复默认设置时才提示；
     * 任何异常都在这里吞掉，绝不向宿主抛错。</p>
     */
    private static void onConfigChanged(ConfigHelper cfg) {
        try {
            boolean changed = refresh();
            if (changed && !loading && !resetting) {
                Log.i("config changed by user, prompting for effect");
                toastChanged();
            }
        } catch (Throwable t) {
            Log.e("config change handling failed", t);
        }
    }

    private static void toastChanged() {
        try {
            WorkshopApi.ui().toast(TOAST_CHANGED, WorkshopApi.Ui.ToastType.Success);
        } catch (Throwable t) {
            Log.e("config change toast failed", t);
        }
    }

    static boolean enabled() {
        return enabled;
    }

    static String mode() {
        return mode;
    }

    static boolean yearDesc() {
        return yearDesc;
    }

    static boolean unknownYearLast() {
        return unknownYearLast;
    }

    static String trackOrder() {
        return trackOrder;
    }

    /**
     * 重新读取配置并应用到静态字段。
     *
     * @return 配置值相比上一次是否确实发生变化
     */
    private static boolean refresh() {
        ConfigHelper cfg = helper;
        if (cfg == null) return false;
        try {
            boolean nextEnabled = cfg.get(KEY_ENABLED, true);
            String nextMode = normalize(cfg.get(KEY_MODE, MODE_YEAR_THEN_NAME));
            boolean nextYearDesc = cfg.get(KEY_YEAR_DESC, false);
            boolean nextUnknownLast = cfg.get(KEY_UNKNOWN_LAST, true);
            String nextTrackOrder = normalizeTrackOrder(cfg.get(KEY_TRACK_ORDER, Order.TRACK_NUMBER));
            boolean changed = nextEnabled != enabled
                    || !nextMode.equals(mode)
                    || nextYearDesc != yearDesc
                    || nextUnknownLast != unknownYearLast
                    || !nextTrackOrder.equals(trackOrder);
            enabled = nextEnabled;
            mode = nextMode;
            yearDesc = nextYearDesc;
            unknownYearLast = nextUnknownLast;
            trackOrder = nextTrackOrder;
            Log.i("config applied enabled=" + enabled + " mode=" + mode
                    + " yearDesc=" + yearDesc + " unknownYearLast=" + unknownYearLast
                    + " trackOrder=" + trackOrder
                    + " changed=" + changed);
            return changed;
        } catch (Throwable t) {
            Log.e("config refresh failed", t);
            return false;
        }
    }

    private static String normalize(String value) {
        if (MODE_NAME_THEN_YEAR.equals(value)) return MODE_NAME_THEN_YEAR;
        if (MODE_NAME_ONLY.equals(value)) return MODE_NAME_ONLY;
        return MODE_YEAR_THEN_NAME;
    }

    private static String normalizeTrackOrder(String value) {
        return Order.TRACK_TITLE.equals(value) ? Order.TRACK_TITLE : Order.TRACK_NUMBER;
    }

    /** Invoked by the "恢复默认设置" preference button. */
    static void resetDefaults() {
        ConfigHelper cfg = helper;
        if (cfg == null) return;
        resetting = true;
        try {
            cfg.set(KEY_ENABLED, true);
            cfg.set(KEY_MODE, MODE_YEAR_THEN_NAME);
            cfg.set(KEY_YEAR_DESC, false);
            cfg.set(KEY_UNKNOWN_LAST, true);
            cfg.set(KEY_TRACK_ORDER, Order.TRACK_NUMBER);
            cfg.save();
            refresh();
        } catch (Throwable t) {
            Log.e("reset defaults failed", t);
        } finally {
            resetting = false;
        }
    }
}
