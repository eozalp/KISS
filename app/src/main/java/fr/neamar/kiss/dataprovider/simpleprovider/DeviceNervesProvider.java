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
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.searcher.Searcher;

/**
 * Unified .d / .device Device Nerves Hub.
 *
 * Groups every SystemNerves hardware, display, audio, telemetry, floating panel,
 * parameterized control, privacy/hands-free reflex, accessibility action, and wireless tool
 * under one discoverable, searchable domain.
 */
public class DeviceNervesProvider extends SearchProvider {

    public static final String TARGET_NERVE_PREFIX = "nerve:";
    public static final String TARGET_ACTION_DROP = "action:drop";
    public static final String TARGET_ACTION_QR = "action:qr";
    public static final String TARGET_ACTION_DOC = "action:doc";
    public static final String TARGET_PERM_CONTACTS = "permission:contacts";
    public static final String TARGET_PERM_CALL_LOG = "permission:call_log";
    public static final String TARGET_CHAIN_PREFIX = "chain:";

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
        final boolean acceptsParam;

        NerveItem(String key, String[] aliases, @StringRes int titleRes, @StringRes int descRes,
                  @DrawableRes int iconRes, String target) {
            this(key, aliases, titleRes, descRes, iconRes, target, false);
        }

        NerveItem(String key, String[] aliases, @StringRes int titleRes, @StringRes int descRes,
                  @DrawableRes int iconRes, String target, boolean acceptsParam) {
            this.key = key;
            this.aliases = aliases;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.iconRes = iconRes;
            this.target = target;
            this.acceptsParam = acceptsParam;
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
            // Live Telemetry & Vitals
            new NerveItem("now", new String[]{"pulse", "live"}, R.string.nerve_live_pulse, R.string.nerve_live_pulse_desc,
                    R.drawable.ic_smart_bolt, TARGET_NERVE_PREFIX + SystemNerves.NERVE_LIVE_PULSE),
            new NerveItem("info", new String[]{"vitals", "status", "sys"}, R.string.nerve_vitals, R.string.nerve_vitals_desc,
                    R.drawable.setting_info, TARGET_NERVE_PREFIX + SystemNerves.NERVE_DEVICE_VITALS),
            new NerveItem("b", new String[]{"bat", "battery"}, R.string.nerve_battery, R.string.nerve_battery_desc,
                    R.drawable.setting_battery, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BATTERY_INFO),
            new NerveItem("ram", new String[]{"mem", "memory", "uptime"}, R.string.nerve_ram, R.string.nerve_ram_desc,
                    R.drawable.setting_dev, TARGET_NERVE_PREFIX + SystemNerves.NERVE_RAM_INFO),
            new NerveItem("s", new String[]{"storage", "disk"}, R.string.nerve_storage, R.string.nerve_storage_desc,
                    R.drawable.setting_storage, TARGET_NERVE_PREFIX + SystemNerves.NERVE_STORAGE_INFO),
            new NerveItem("ip", new String[]{"lan"}, R.string.nerve_ip, R.string.nerve_ip_desc,
                    R.drawable.ic_smart_beam, TARGET_NERVE_PREFIX + SystemNerves.NERVE_LOCAL_IP),

            // Parameterized Precision Nerves
            new NerveItem("br", new String[]{"bright", "brightness"}, R.string.nerve_bright_pct, R.string.nerve_bright_pct_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BRIGHT_PCT, true),
            new NerveItem("v", new String[]{"volume"}, R.string.nerve_vol_pct, R.string.nerve_vol_pct_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_VOL_PCT, true),
            new NerveItem("t", new String[]{"timer", "countdown"}, R.string.nerve_timer, R.string.nerve_timer_desc,
                    R.drawable.ic_timer, TARGET_NERVE_PREFIX + SystemNerves.NERVE_QUICK_TIMER, true),
            new NerveItem("torch", new String[]{"flash", "light"}, R.string.nerve_torch, R.string.nerve_torch_desc,
                    R.drawable.ic_smart_bolt, TARGET_NERVE_PREFIX + SystemNerves.NERVE_TORCH, true),

            // Floating System Panels & Connectivity
            new NerveItem("wifi", new String[]{"net", "internet"}, R.string.nerve_wifi_panel, R.string.nerve_wifi_panel_desc,
                    R.drawable.setting_wifi, TARGET_NERVE_PREFIX + SystemNerves.NERVE_WIFI_PANEL),
            new NerveItem("vol", new String[]{"mixer", "sound"}, R.string.nerve_vol_panel, R.string.nerve_vol_panel_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_VOL_PANEL),
            new NerveItem("bt", new String[]{"bluetooth"}, R.string.nerve_bt, R.string.nerve_bt_desc,
                    R.drawable.setting_bluetooth, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BT_SETTINGS),
            new NerveItem("nfc", new String[]{}, R.string.nerve_nfc, R.string.nerve_nfc_desc,
                    R.drawable.setting_nfc, TARGET_NERVE_PREFIX + SystemNerves.NERVE_NFC_PANEL),
            new NerveItem("hot", new String[]{"hotspot", "tether"}, R.string.nerve_hotspot, R.string.nerve_hotspot_desc,
                    R.drawable.setting_tethering, TARGET_NERVE_PREFIX + SystemNerves.NERVE_HOTSPOT),
            new NerveItem("vpn", new String[]{}, R.string.nerve_vpn, R.string.nerve_vpn_desc,
                    R.drawable.setting_vpn, TARGET_NERVE_PREFIX + SystemNerves.NERVE_VPN),
            new NerveItem("cast", new String[]{"mirror"}, R.string.nerve_cast, R.string.nerve_cast_desc,
                    R.drawable.setting_cast, TARGET_NERVE_PREFIX + SystemNerves.NERVE_CAST),
            new NerveItem("air", new String[]{"airplane", "flight"}, R.string.nerve_airplane, R.string.nerve_airplane_desc,
                    R.drawable.setting_airplane, TARGET_NERVE_PREFIX + SystemNerves.NERVE_AIRPLANE),
            new NerveItem("night", new String[]{"eye", "bluelight"}, R.string.nerve_night, R.string.nerve_night_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_NIGHT_LIGHT),

            // Wireless, Privacy & Hands-Free Reflexes
            new NerveItem("drop", new String[]{"beam", "share"}, R.string.nerve_drop, R.string.nerve_drop_desc,
                    R.drawable.ic_smart_beam, TARGET_ACTION_DROP),
            new NerveItem("qr", new String[]{"code"}, R.string.nerve_qr, R.string.nerve_qr_desc,
                    R.drawable.ic_smart_qr, TARGET_ACTION_QR),
            new NerveItem("clean", new String[]{"wipe", "clearclip"}, R.string.nerve_clean_clip, R.string.nerve_clean_clip_desc,
                    R.drawable.ic_smart_delete, TARGET_NERVE_PREFIX + SystemNerves.NERVE_CLEAR_CLIPBOARD),
            new NerveItem("read", new String[]{"say", "speak", "tts"}, R.string.nerve_read_clip, R.string.nerve_read_clip_desc,
                    R.drawable.setting_volume, TARGET_NERVE_PREFIX + SystemNerves.NERVE_READ_CLIPBOARD),
            new NerveItem("cam", new String[]{"camera", "photo"}, R.string.nerve_cam, R.string.nerve_cam_desc,
                    R.drawable.ic_smart_snap, TARGET_NERVE_PREFIX + SystemNerves.NERVE_CAMERA),
            new NerveItem("rec", new String[]{"video", "record"}, R.string.nerve_rec, R.string.nerve_rec_desc,
                    R.drawable.ic_smart_snap, TARGET_NERVE_PREFIX + SystemNerves.NERVE_VIDEO_CAM),
            new NerveItem("ts", new String[]{"time", "timestamp"}, R.string.nerve_ts, R.string.nerve_ts_desc,
                    R.drawable.ic_smart_copy, TARGET_NERVE_PREFIX + SystemNerves.NERVE_COPY_TIMESTAMP),

            // Display & Sound Presets
            new NerveItem("dim", new String[]{"low", "dark"}, R.string.nerve_dim, R.string.nerve_dim_desc,
                    R.drawable.setting_display, TARGET_NERVE_PREFIX + SystemNerves.NERVE_BRIGHT_LOW),
            new NerveItem("max", new String[]{"high"}, R.string.nerve_max, R.string.nerve_max_desc,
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

            // Screen & Accessibility Global Actions
            new NerveItem("lock", new String[]{"sleep"}, R.string.nerve_lock, R.string.nerve_lock_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_LOCK),
            new NerveItem("shot", new String[]{"screenshot"}, R.string.nerve_shot, R.string.nerve_shot_desc,
                    R.drawable.ic_smart_snap, TARGET_NERVE_PREFIX + SystemNerves.NERVE_SCREENSHOT),
            new NerveItem("shade", new String[]{"notif"}, R.string.nerve_shade, R.string.nerve_shade_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_NOTIF_SHADE),
            new NerveItem("qs", new String[]{"quicksettings"}, R.string.nerve_qs, R.string.nerve_qs_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_QUICK_SETTINGS),
            new NerveItem("split", new String[]{"splitscreen"}, R.string.nerve_split, R.string.nerve_split_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_SPLIT_SCREEN),
            new NerveItem("power", new String[]{"shutdown"}, R.string.nerve_power, R.string.nerve_power_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_POWER_MENU),
            new NerveItem("recents", new String[]{"appswitcher"}, R.string.nerve_recents, R.string.nerve_recents_desc,
                    R.drawable.setting_accessibility, TARGET_NERVE_PREFIX + SystemNerves.NERVE_RECENTS)
    };

    private final Context context;

    public DeviceNervesProvider(@NonNull Context context) {
        super(context);
        this.context = context.getApplicationContext();
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        CommandFilter.Parsed filter = CommandFilter.parse(query);

        List<CommandPojo> results = new ArrayList<>();
        int baseRel = 1000;

        for (NerveItem item : ITEMS) {
            if (searcher.isCancelled()) {
                return;
            }
            boolean facetMatched = false;
            if (!filter.isDiscover && filter.hasFilters()) {
                if (!filter.matchesAllFacets(item::matchesFacet)) {
                    continue;
                }
                facetMatched = true;
            }

            boolean passingParam = facetMatched && item.acceptsParam && !filter.searchPart.isEmpty();
            String baseTitle = context.getString(item.titleRes);
            String title = passingParam
                    ? (".d." + item.key + " " + filter.searchPart + " — " + baseTitle)
                    : (".d." + item.key + " — " + baseTitle);
            String desc = context.getString(item.descRes);
            if (item.target.startsWith(TARGET_NERVE_PREFIX)) {
                String nerveId = item.target.substring(TARGET_NERVE_PREFIX.length());
                String live = SystemNerves.getLiveSubtitle(context, nerveId);
                if (live != null && !live.isEmpty()) {
                    desc = live;
                }
            }

            if (!passingParam && !filter.searchPart.isEmpty()) {
                String raw = title + " " + desc + " " + item.key;
                StringNormalizer.Result norm = StringNormalizer.normalizeWithResult(raw, false);
                if (!filter.matchesText(raw, norm)) {
                    continue;
                }
            }

            String target = passingParam
                    ? (item.target + "|" + filter.searchPart)
                    : item.target;

            CommandPojo pojo = new CommandPojo(
                    CommandPojo.SCHEME + "device/" + item.key + (passingParam ? "/" + filter.searchPart : ""),
                    title,
                    desc,
                    ".d." + item.key + (item.acceptsParam ? " " : ""),
                    item.iconRes,
                    target
            );
            int exactBoost = (!filter.includeFacets.isEmpty() && item.key.equalsIgnoreCase(filter.includeFacets.get(0))) ? 500 : 0;
            pojo.relevance = baseRel-- + exactBoost;
            results.add(pojo);
        }

        if ("az".equals(filter.sortMode)) {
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

    @androidx.annotation.Nullable
    public static String resolveNerveIdByKey(@NonNull String key) {
        for (NerveItem item : ITEMS) {
            if (item.matchesFacet(key) && item.target.startsWith(TARGET_NERVE_PREFIX)) {
                return item.target.substring(TARGET_NERVE_PREFIX.length());
            }
        }
        return null;
    }

    @Override
    public boolean mayFindById(String id) {
        return id != null && id.startsWith(CommandPojo.SCHEME + "device/");
    }

    @Override
    public fr.neamar.kiss.pojo.Pojo findById(String id) {
        return id == null ? null : findById(context, id);
    }

    @androidx.annotation.Nullable
    public static CommandPojo findById(@NonNull Context context, @NonNull String id) {
        String prefix = CommandPojo.SCHEME + "device/";
        if (!id.startsWith(prefix)) {
            return null;
        }
        String key = id.substring(prefix.length());
        for (NerveItem item : ITEMS) {
            if (item.key.equals(key)) {
                String title = ".d." + item.key + " — " + context.getString(item.titleRes);
                String desc = context.getString(item.descRes);
                return new CommandPojo(id, title, desc, ".d." + item.key, item.iconRes, item.target);
            }
        }
        return null;
    }
}
