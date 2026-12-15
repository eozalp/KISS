package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.command.SystemNerves;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.FileSearchMatcher;

/**
 * Unified .d / .device Device Nerves Hub.
 *
 * Groups every SystemNerves hardware, display, audio, info, and wireless action
 * under one discoverable, searchable domain:
 * - .d / .d.      -> browse all device nerves
 * - .d.b          -> Battery & health
 * - .d.s          -> Storage summary
 * - .d.ip         -> Local Wi-Fi IP
 * - .d.torch      -> Flashlight toggle
 * - .d.dim/.max/.auto/.awake/.rot -> Display controls
 * - .d.silent/.vibe/.ring/.dnd/.mute -> Sound controls
 * - .d.lock/.shot -> Screen controls
 * - .d.drop/.qr   -> Wi-Fi Drop & Clipboard QR
 */
public class DeviceNervesProvider extends SearchProvider {

    public static final String TARGET_NERVE_PREFIX = "nerve:";
    public static final String TARGET_ACTION_DROP = "action:drop";
    public static final String TARGET_ACTION_QR = "action:qr";
    public static final String TARGET_ACTION_DOC = "action:doc";
    public static final String TARGET_PERM_CONTACTS = "permission:contacts";
    public static final String TARGET_PERM_CALL_LOG = "permission:call_log";

    private static final class NerveItem {
        final String key;
        final String[] aliases;
        @StringRes
        final int titleRes;
        @StringRes
        final int descRes;
        @DrawableRes
        final int iconRes;
        final String target;

        NerveItem(String key, String[] aliases, @StringRes int titleRes, @StringRes int descRes,
                  @DrawableRes int iconRes, String target) {
            this.key = key;
            this.aliases = aliases;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.iconRes = iconRes;
            this.target = target;
        }

        boolean matchesFacet(@NonNull String facet) {
            String f = facet.toLowerCase(Locale.ROOT);
            if (key.equals(f)) {
                return true;
            }
            for (String a : aliases) {
                if (a.equals(f)) {
                    return true;
                }
            }
            return key.startsWith(f);
        }
    }

    private static final NerveItem[] ITEMS = new NerveItem[]{
            new NerveItem("b", new String[]{"bat", "battery"}, R.string.nerve_battery, R.string.nerve_battery_desc,
                    R.drawable.setting_battery, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BATTERY_INFO),
            new NerveItem("s", new String[]{"storage", "disk"}, R.string.nerve_storage, R.string.nerve_storage_desc,
                    R.drawable.setting_storage, TARGET_NERVE_PREFIX + SystemNerves.NERVE_STORAGE_INFO),
            new NerveItem("ip", new String[]{"wifi", "lan"}, R.string.nerve_ip, R.string.nerve_ip_desc,
                    R.drawable.ic_smart_beam, TARGET_NERVE_PREFIX + SystemNerves.NERVE_LOCAL_IP),
            new NerveItem("torch", new String[]{"t", "flash", "light"}, R.string.nerve_torch, R.string.nerve_torch_desc,
                    R.drawable.ic_smart_bolt, TARGET_NERVE_PREFIX + SystemNerves.NERVE_TORCH),
            new NerveItem("drop", new String[]{"beam", "share"}, R.string.nerve_drop, R.string.nerve_drop_desc,
                    R.drawable.ic_smart_beam, TARGET_ACTION_DROP),
            new NerveItem("qr", new String[]{"code"}, R.string.nerve_qr, R.string.nerve_qr_desc,
                    R.drawable.ic_smart_qr, TARGET_ACTION_QR),
            new NerveItem("dim", new String[]{"low", "dark"}, R.string.nerve_dim, R.string.nerve_dim_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BRIGHT_LOW),
            new NerveItem("max", new String[]{"bright", "high"}, R.string.nerve_max, R.string.nerve_max_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BRIGHT_HIGH),
            new NerveItem("auto", new String[]{"autobright"}, R.string.nerve_auto, R.string.nerve_auto_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BRIGHT_AUTO),
            new NerveItem("awake", new String[]{"keep"}, R.string.nerve_awake, R.string.nerve_awake_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_AWAKE_TOGGLE),
            new NerveItem("rot", new String[]{"rotate"}, R.string.nerve_rotate, R.string.nerve_rotate_desc,
                    R.drawable.ic_smart_rotate, TARGET_NERVE_PREFIX + SystemNerves.NERVE_ROTATE_TOGGLE),
            new NerveItem("silent", new String[]{"sil"}, R.string.nerve_silent, R.string.nerve_silent_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_SILENT),
            new NerveItem("vibe", new String[]{"vibrate"}, R.string.nerve_vibrate, R.string.nerve_vibrate_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_VIBRATE),
            new NerveItem("ring", new String[]{"normal"}, R.string.nerve_ring, R.string.nerve_ring_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_NORMAL),
            new NerveItem("dnd", new String[]{"quiet"}, R.string.nerve_dnd, R.string.nerve_dnd_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_DND_TOGGLE),
            new NerveItem("mute", new String[]{"media"}, R.string.nerve_mute, R.string.nerve_mute_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_MUTE_MEDIA),
            new NerveItem("lock", new String[]{"sleep"}, R.string.nerve_lock, R.string.nerve_lock_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_LOCK),
            new NerveItem("shot", new String[]{"screenshot"}, R.string.nerve_shot, R.string.nerve_shot_desc,
                    R.drawable.ic_smart_snap, TARGET_NERVE_PREFIX + SystemNerves.NERVE_SCREENSHOT)
    };

    private final Context context;

    public DeviceNervesProvider(@NonNull Context context) {
        super(context);
        this.context = context.getApplicationContext();
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        String safeQuery = query == null ? "" : query.trim();
        CommandFilter filter = CommandFilter.parse(safeQuery);
        FileSearchMatcher matcher = filter.textQuery.isEmpty() ? null : FileSearchMatcher.compile(filter.textQuery);

        List<CommandPojo> results = new ArrayList<>();
        int baseRel = 1000;

        for (NerveItem item : ITEMS) {
            if (searcher.isCancelled()) {
                return;
            }
            if (!filter.isDiscovery && filter.hasFilters()) {
                if (!filter.matchesAllFacets(item::matchesFacet)) {
                    continue;
                }
            }
            String title = ".d." + item.key + " — " + context.getString(item.titleRes);
            String desc = context.getString(item.descRes);
            if (matcher != null && !matcher.matches(title) && !matcher.matches(desc) && !matcher.matches(item.key)) {
                continue;
            }

            CommandPojo pojo = new CommandPojo(
                    CommandPojo.SCHEME + "device/" + item.key,
                    title,
                    desc,
                    ".d." + item.key,
                    item.iconRes,
                    item.target
            );
            int exactBoost = (!filter.includeFacets.isEmpty() && item.key.equalsIgnoreCase(filter.includeFacets.get(0))) ? 500 : 0;
            pojo.relevance = baseRel-- + exactBoost;
            results.add(pojo);
        }

        if (filter.sortMode == CommandFilter.SortMode.ALPHA) {
            Collections.sort(results, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            int r = 1000;
            for (CommandPojo p : results) {
                p.relevance = r--;
            }
        }

        for (CommandPojo pojo : results) {
            if (searcher.isCancelled() || !searcher.addResult(pojo)) {
                return;
            }
        }
    }
}
