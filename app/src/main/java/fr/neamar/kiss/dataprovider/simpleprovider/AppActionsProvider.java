package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.ActionGardenCatalog;
import fr.neamar.kiss.command.ActionGardenCatalog.Category;
import fr.neamar.kiss.command.ActionGardenCatalog.GardenItem;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.AppActionPojo;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;

/**
 * Live .a / .act App Capability & Action Map provider.
 *
 * Mines every installed app's OS-registered capabilities and exposes them through
 * the unified 4-part grammar:
 * - .a.               -> filter discovery (.a.s, .a.q, .a.w, .a.t, .a.c, .a.go, .a.u)
 * - .a <app/action>   -> search all mined capabilities across the device
 * - .a.w keep milk    -> smart app + payload split (sends "milk" straight into Google Keep)
 * - .a.q spotify jazz -> searches/plays "jazz" straight inside Spotify
 * - .a.no.go          -> exclude deep screens
 * - .a.az             -> alphabetical sort
 */
public class AppActionsProvider extends SimpleProvider<Pojo> implements PaginatedProvider {
    private final Context context;
    private final PageCursor<Pojo> pageCursor = new PageCursor<>();

    public AppActionsProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public void reload(ReloadFilter filter) {
        ActionGardenCatalog.invalidateCache();
        pageCursor.clear();
    }

    @Override
    public boolean hasMorePages() {
        return pageCursor.hasMore();
    }

    @NonNull
    @Override
    public List<? extends Pojo> loadNextPage() {
        return pageCursor.loadNextPage();
    }

    @Override
    public void clearPageSession() {
        pageCursor.clear();
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        pageCursor.clear();
        CommandFilter.Parsed filter = CommandFilter.parse(query);

        if (filter.isDiscover) {
            emitFilterDiscovery(searcher);
            return;
        }

        List<GardenItem> allCapabilities = ActionGardenCatalog.discoverAppCapabilitiesCached(context);
        List<String> recentIds = fr.neamar.kiss.command.AppActionHistory.getRecentIds(context);
        boolean recentOnly = filter.hasInclude("r", "recent");

        // Pre-split first token + remaining payload for zero-setup argument passing (e.g. ".a.w keep buy milk")
        String searchPart = filter.searchPart;
        String firstToken = "";
        String restPayload = "";
        int firstSpace = searchPart.indexOf(' ');
        if (firstSpace > 0 && firstSpace < searchPart.length() - 1) {
            firstToken = searchPart.substring(0, firstSpace).trim().toLowerCase(Locale.ROOT);
            restPayload = searchPart.substring(firstSpace + 1).trim();
        }

        List<Pojo> targetedMatched = new ArrayList<>();
        List<Pojo> recentMatched = new ArrayList<>();
        List<Pojo> matched = new ArrayList<>();
        List<Pojo> broadcastMatched = new ArrayList<>();

        for (GardenItem item : allCapabilities) {
            if (searcher.isCancelled()) {
                return;
            }
            String baseId = AppActionPojo.SCHEME + item.id;
            boolean isRecent = recentIds.contains(baseId);
            if (recentOnly && !isRecent) {
                continue;
            }
            if (filter.hasFilters() && !filter.matchesAllFacets(f -> matchesCategoryFacet(item.category, f))) {
                continue;
            }

            String payload = "";
            boolean isTargeted = false;
            boolean isBroadcast = false;
            if (!searchPart.isEmpty()) {
                String raw = item.title + " " + item.description + " " + item.suggestedTrigger
                        + (item.iconPackage != null ? " " + item.iconPackage : "");
                StringNormalizer.Result norm = StringNormalizer.normalizeWithResult(raw, false);

                boolean fullMatch = filter.matchesText(raw, norm);
                boolean appTargetedMatch = false;

                if (!firstToken.isEmpty() && !restPayload.isEmpty() && acceptsPayload(item.category)) {
                    String lowerTitle = item.title.toLowerCase(Locale.ROOT);
                    String lowerPkg = item.iconPackage != null ? item.iconPackage.toLowerCase(Locale.ROOT) : "";
                    if (lowerTitle.contains(firstToken)
                            || item.suggestedTrigger.equalsIgnoreCase(firstToken)
                            || lowerPkg.contains(firstToken)) {
                        appTargetedMatch = true;
                        payload = restPayload;
                        isTargeted = true;
                    }
                }

                if (!appTargetedMatch && !fullMatch) {
                    // When a capability filter is active (e.g. ".a.w blah blah", ".a.q jazz", ".a.t bonjour",
                    // ".a.u istanbul", ".a.c dentist"), pass the full argument to EVERY app in that category!
                    if (filter.hasFilters() && !recentOnly && acceptsPayload(item.category)) {
                        payload = searchPart;
                        isBroadcast = true;
                    } else {
                        continue;
                    }
                }
            }

            String badge = categoryBadge(item.category);
            String subtitle = !payload.isEmpty()
                    ? ("→ \"" + payload + "\" · " + badge)
                    : (badge + " · " + item.description);

            AppActionPojo pojo = new AppActionPojo(
                    AppActionPojo.SCHEME + item.id + (payload.isEmpty() ? "" : "/" + payload.hashCode()),
                    item.title,
                    subtitle,
                    item.category,
                    item.templateVerb,
                    payload,
                    item.suggestedTrigger,
                    item.iconPackage,
                    item.fallbackIconRes
            );
            if (isTargeted) {
                targetedMatched.add(pojo);
            } else if (isBroadcast) {
                if (isRecent) {
                    recentMatched.add(pojo);
                } else {
                    broadcastMatched.add(pojo);
                }
            } else if (isRecent) {
                recentMatched.add(pojo);
            } else {
                matched.add(pojo);
            }
        }

        if (!recentMatched.isEmpty()) {
            Collections.sort(recentMatched, (a, b) -> {
                int ia = recentIds.indexOf(stripPayloadSuffix(a.id));
                int ib = recentIds.indexOf(stripPayloadSuffix(b.id));
                return Integer.compare(ia, ib);
            });
        }

        List<Pojo> finalList = new ArrayList<>(
                targetedMatched.size() + recentMatched.size() + matched.size() + broadcastMatched.size());
        finalList.addAll(targetedMatched);
        finalList.addAll(recentMatched);
        finalList.addAll(matched);
        finalList.addAll(broadcastMatched);

        if ("az".equals(filter.sortMode)) {
            Collections.sort(finalList, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        } else if ("old".equals(filter.sortMode)) {
            Collections.reverse(finalList);
        }

        pageCursor.emitFirstPage(finalList, searcher, 1000);
    }

    private static String stripPayloadSuffix(@NonNull String id) {
        int slash = id.lastIndexOf('/');
        if (slash > AppActionPojo.SCHEME.length()) {
            String tail = id.substring(slash + 1);
            if (tail.matches("-?\\d+")) {
                return id.substring(0, slash);
            }
        }
        return id;
    }

    @Override
    public boolean mayFindById(String id) {
        return id != null && id.startsWith(AppActionPojo.SCHEME);
    }

    @Override
    public Pojo findById(String id) {
        return id == null ? null : findById(context, id);
    }

    @androidx.annotation.Nullable
    public static AppActionPojo findById(@NonNull Context context, @NonNull String id) {
        if (!id.startsWith(AppActionPojo.SCHEME)) {
            return null;
        }
        String rawId = id.substring(AppActionPojo.SCHEME.length());
        for (GardenItem item : ActionGardenCatalog.discoverAppCapabilitiesCached(context)) {
            if (item.id.equals(rawId)) {
                return new AppActionPojo(
                        id, item.title, item.description, item.category,
                        item.templateVerb, "", item.suggestedTrigger,
                        item.iconPackage, item.fallbackIconRes);
            }
        }
        return null;
    }

    private void emitFilterDiscovery(@NonNull Searcher searcher) {
        int rel = 1000;
        CommandPojo[] items = new CommandPojo[]{
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/r",
                        ".a.r — " + context.getString(R.string.filter_act_recent),
                        context.getString(R.string.filter_act_recent_desc),
                        ".a.r ",
                        R.drawable.ic_timer
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/s",
                        ".a.s — " + context.getString(R.string.filter_act_shortcuts),
                        context.getString(R.string.filter_act_shortcuts_desc),
                        ".a.s ",
                        R.drawable.ic_smart_bolt
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/q",
                        ".a.q — " + context.getString(R.string.filter_act_search),
                        context.getString(R.string.filter_act_search_desc),
                        ".a.q ",
                        R.drawable.ic_search
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/w",
                        ".a.w — " + context.getString(R.string.filter_act_send),
                        context.getString(R.string.filter_act_send_desc),
                        ".a.w ",
                        R.drawable.ic_action_share
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/t",
                        ".a.t — " + context.getString(R.string.filter_act_text),
                        context.getString(R.string.filter_act_text_desc),
                        ".a.t ",
                        R.drawable.ic_smart_edit
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/c",
                        ".a.c — " + context.getString(R.string.filter_act_create),
                        context.getString(R.string.filter_act_create_desc),
                        ".a.c ",
                        R.drawable.ic_smart_add
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/go",
                        ".a.go — " + context.getString(R.string.filter_act_screens),
                        context.getString(R.string.filter_act_screens_desc),
                        ".a.go ",
                        R.drawable.setting_apps
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/u",
                        ".a.u — " + context.getString(R.string.filter_act_uri),
                        context.getString(R.string.filter_act_uri_desc),
                        ".a.u ",
                        R.drawable.ic_public
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/f",
                        ".a.f — " + context.getString(R.string.filter_act_files),
                        context.getString(R.string.filter_act_files_desc),
                        ".a.f ",
                        R.drawable.setting_storage
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "appactions/filter/tile",
                        ".a.tile — " + context.getString(R.string.filter_act_tiles),
                        context.getString(R.string.filter_act_tiles_desc),
                        ".a.tile ",
                        R.drawable.ic_smart_bolt
                )
        };
        for (CommandPojo item : items) {
            item.relevance = rel--;
            if (!searcher.addResult(item)) {
                return;
            }
        }
    }

    private static boolean matchesCategoryFacet(@NonNull Category cat, @NonNull String facet) {
        switch (facet.toLowerCase(Locale.ROOT)) {
            case "s":
            case "shortcut":
            case "shortcuts":
                return cat == Category.APP_SHORTCUTS;
            case "q":
            case "search":
            case "play":
            case "m":
                return cat == Category.SEARCH_IN_APP || cat == Category.MEDIA_PLAY;
            case "w":
            case "send":
            case "share":
                return cat == Category.SEND_TO_APP;
            case "t":
            case "text":
                return cat == Category.TEXT_TOOLS;
            case "c":
            case "create":
            case "new":
                return cat == Category.CREATE_CAPTURE;
            case "go":
            case "screen":
            case "screens":
                return cat == Category.DEEP_SCREENS;
            case "u":
            case "uri":
            case "link":
            case "l":
                return cat == Category.URI_HANDLERS;
            case "f":
            case "file":
            case "files":
            case "mime":
                return cat == Category.FILE_HANDLERS;
            case "tile":
            case "tiles":
            case "qs":
                return cat == Category.QS_TILES;
            case "r":
            case "recent":
                return true;
            default:
                return true;
        }
    }

    private static boolean acceptsPayload(@NonNull Category cat) {
        return cat == Category.SEND_TO_APP
                || cat == Category.SEARCH_IN_APP
                || cat == Category.MEDIA_PLAY
                || cat == Category.TEXT_TOOLS
                || cat == Category.URI_HANDLERS
                || cat == Category.CREATE_CAPTURE;
    }

    @NonNull
    private String categoryBadge(@NonNull Category cat) {
        switch (cat) {
            case APP_SHORTCUTS:
                return context.getString(R.string.filter_act_shortcuts);
            case MEDIA_PLAY:
            case SEARCH_IN_APP:
                return context.getString(R.string.filter_act_search);
            case SEND_TO_APP:
                return context.getString(R.string.filter_act_send);
            case TEXT_TOOLS:
                return context.getString(R.string.filter_act_text);
            case CREATE_CAPTURE:
                return context.getString(R.string.filter_act_create);
            case DEEP_SCREENS:
                return context.getString(R.string.filter_act_screens);
            case URI_HANDLERS:
                return context.getString(R.string.filter_act_uri);
            case FILE_HANDLERS:
                return context.getString(R.string.filter_act_files);
            case QS_TILES:
                return context.getString(R.string.filter_act_tiles);
            default:
                return context.getString(R.string.cmd_app_actions_title);
        }
    }
}
