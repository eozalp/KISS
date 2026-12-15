package fr.neamar.kiss.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.utils.ClipboardUtils;

/**
 * Comprehensive Frosted Documentation Modal (.h.doc).
 *
 * Features:
 * - Live search/filter across every command, filter, and shortcut
 * - Tap any command row to try it immediately in the search bar
 * - Minimizable into a floating top chip so you can reference it while typing
 * - Expandable to edge-to-edge Fullscreen
 */
public final class CommandDocsSheet {

    private static final class DocEntry {
        final String command;
        final String summary;
        final String tryQuery;

        DocEntry(String command, String summary, String tryQuery) {
            this.command = command;
            this.summary = summary;
            this.tryQuery = tryQuery;
        }
    }

    private static final class DocSection {
        final String title;
        final DocEntry[] entries;

        DocSection(String title, DocEntry... entries) {
            this.title = title;
            this.entries = entries;
        }
    }

    private static final DocSection[] SECTIONS = new DocSection[]{
            new DocSection(
                    "THE 4-PART GRAMMAR",
                    new DocEntry(".<domain>.<filter> <search>  .",
                            "Domain -> dot filters -> search text (supports * and regex) -> Space+. for Keyboard Action Mode",
                            ".f.t.i "),
                    new DocEntry(".x.",
                            "Type a trailing dot after any domain (.f., .s., .n., .c., .i., .p., .k., .d.) to discover all its filters",
                            ".f."),
                    new DocEntry("..",
                            "Search everything at once (apps, contacts, files, notifications, calendar, settings)",
                            ".. ")
            ),
            new DocSection(
                    "ALL 14 DOMAINS",
                    new DocEntry(".b  (Books & EPUB)", "Fullscreen EPUB bookshelf with auto-progress, bookmarks (.b.m) & reading themes", ".b"),
                    new DocEntry(".a  (App Actions)", "Live map of every installed app's shortcuts, search, send, create & deep screens", ".a."),
                    new DocEntry(".f  (Files)", "Browse storage, search by name/glob/regex, lazy-load all folders & files", ".f "),
                    new DocEntry(".s  (Messages)", "Read SMS, copy OTP codes in 1 tap, filter unread/links/threads", ".s "),
                    new DocEntry(".n  (Notifications)", "Search & peek active notifications, dismiss or jump straight to app", ".n "),
                    new DocEntry(".c  (Calendar)", "Upcoming, today, week, or past events with 1-tap quick create", ".c "),
                    new DocEntry(".i  (Quick Notes)", "Capture instant notes or search saved thoughts", ".i "),
                    new DocEntry(".p  (Apps & Packages)", "Inspect, share APK, sort by size/newest, or uninstall apps", ".p "),
                    new DocEntry(".k  (Contacts & Calls)", "Favorites, recent calls, missed calls, and A-Z contact directory", ".k "),
                    new DocEntry(".d  (Device Nerves)", "Hardware toggles, battery, storage, local IP, brightness, sound & Wi-Fi tools", ".d."),
                    new DocEntry(".v  (Clipboard)", "Instant actions on your copied text, links, numbers, or QR", ".v"),
                    new DocEntry(".m  (Media)", "Play, pause, next, previous track controls", ".m"),
                    new DocEntry(".h  (Help & Guide)", "Interactive command hints and this documentation (.h.doc)", ".h"),
                    new DocEntry("Action Garden", "Build your own custom .verbs, shortcuts, and multi-step macros in Settings", ".h verb")
            ),
            new DocSection(
                    "MULTI-FILTER CHAINING & EXCLUSIONS",
                    new DocEntry(".f.t.i", "Chain filters: Photos taken today", ".f.t.i"),
                    new DocEntry(".f.dl.big", "Chain filters: Largest files in Downloads", ".f.dl.big"),
                    new DocEntry(".f.big.no.v", "Exclude with .no.: Large files except videos", ".f.big.no.v"),
                    new DocEntry(".s.u.o", "Chain filters: Unread OTP codes only", ".s.u.o"),
                    new DocEntry(".s.no.o", "Exclude with .no.: Human messages only (hides verification codes)", ".s.no.o"),
                    new DocEntry(".p.no.s", "Exclude with .no.: User-installed apps only", ".p.no.s"),
                    new DocEntry(".k.f", "Contacts: Starred / Favorite contacts", ".k.f"),
                    new DocEntry(".k.r  /  .k.m", "Call Log: Recent calls or Missed calls", ".k.r")
            ),
            new DocSection(
                    "UNIVERSAL SORT MODIFIERS",
                    new DocEntry(".new", "Newest first (default for Files, SMS, Notifications, Notes, Apps)", ".f.new"),
                    new DocEntry(".old", "Oldest first (works across .f, .s, .n, .c, .i, .p, .k)", ".s.old"),
                    new DocEntry(".az", "Alphabetical A-Z (works across .f, .s, .n, .c, .i, .p, .k, .d)", ".p.az"),
                    new DocEntry(".big", "Largest first (Files by size, Apps by APK size)", ".p.big")
            ),
            new DocSection(
                    "BOOKSHELF & EPUB READER (.b)",
                    new DocEntry(".b  /  .b <title>", "Browse all EPUB books on your device — currently reading books float to #1 with %", ".b"),
                    new DocEntry(".b.r  /  .b.m", "Currently reading (.b.r) or all saved Bookmarks across every book (.b.m)", ".b.m"),
                    new DocEntry(".b.az  /  .b.big", "Sort library alphabetically or by file size", ".b.az"),
                    new DocEntry("Reader Controls", "Tap center for HUD (Bookmark, TOC, Aa Themes/Fonts, Minimize), edges or Volume keys to turn pages", "")
            ),
            new DocSection(
                    "APP CAPABILITY MAP (.a) — LIVE MINING",
                    new DocEntry(".a <app>  /  .a.r", "Every mined capability of an app, or your most-used recent capabilities (.a.r)", ".a "),
                    new DocEntry(".a.s", "App Shortcuts (LauncherApps static & dynamic shortcuts across all apps)", ".a.s "),
                    new DocEntry(".a.q <app> <query>", "Search or play inside any app (e.g. .a.q spotify chill jazz)", ".a.q "),
                    new DocEntry(".a.w <app> <text>", "Send text straight into any app (or clipboard if text omitted)", ".a.w "),
                    new DocEntry(".a.t <app> <text>", "Process text in installed tools (Translate, Dictionary, Notes)", ".a.t "),
                    new DocEntry(".a.c  /  .a.f", "Create & Capture (.a.c) & MIME File Handlers (.a.f pdf/img/vid)", ".a.c "),
                    new DocEntry(".a.go  /  .a.u  /  .a.tile", "Deep screens (.a.go), Custom URI schemes (.a.u), & Quick Settings tiles (.a.tile)", ".a.go "),
                    new DocEntry("Pin or Save .verb", "Long-press any .a or .d row to Pin to Favorites dock, or press Space+. -> v to save as .verb", "")
            ),
            new DocSection(
                    "DEVICE NERVES (.d), LIVE PULSE & CHAINS",
                    new DocEntry(".d.now  /  .d.info", "Live Device Pulse (.d.now) or full Device Vitals (.d.info) frosted card", ".d.now"),
                    new DocEntry(".d.silent ; .d.dim ; .d.dnd", "Chain multiple commands with ';' — press Space+. -> v to save any chain as a .verb", ".d.silent ; .d.dim"),
                    new DocEntry(".d.br 40  /  .d.v 60  /  .d.t 10", "Exact brightness %, media volume %, or quick countdown timer (mins)", ".d.br 40"),
                    new DocEntry(".d.torch  /  .d.torch 3", "Toggle Flashlight or set strength 1–5 (Android 13+)", ".d.torch"),
                    new DocEntry(".d.wifi  /  .d.vol  /  .d.bt  /  .d.nfc", "Floating Internet & Volume panels, Bluetooth, NFC, Hotspot (.d.hot), VPN (.d.vpn)", ".d.wifi"),
                    new DocEntry(".d.clean  /  .d.read  /  .d.ts", "Wipe clipboard securely, Read clipboard aloud (TTS), or Copy timestamp", ".d.clean"),
                    new DocEntry(".d.cam  /  .d.rec  /  .d.night", "Instant Camera, Video recorder, or Night Light", ".d.cam"),
                    new DocEntry(".d.silent / .d.vibe / .d.ring / .d.dnd", "Sound profiles, Do Not Disturb, Mute (.d.mute), Auto-Rotate (.d.rot)", ".d.silent"),
                    new DocEntry(".d.lock / .d.shot / .d.shade / .d.split", "Lock, Screenshot, Notification Shade, Quick Settings (.d.qs), Split Screen", ".d.shade"),
                    new DocEntry(".d.drop  /  .d.qr", "Two-Way Wi-Fi Drop or instant offline QR code from clipboard", ".d.drop")
            ),
            new DocSection(
                    "KEYBOARD ACTION MODE (HANDS ON KEYBOARD)",
                    new DocEntry("Space + .  (or double Space)", "Activate Keyboard Action Mode on the #1 result", ""),
                    new DocEntry("j  /  k", "Move spotlight down / up through results without lifting your thumbs", ""),
                    new DocEntry("1 – 5", "Jump directly to result #1 through #5", ""),
                    new DocEntry("p  /  o  /  s  /  c", "Quick Look peek, Open, Share, or Copy/Call the highlighted item", ""),
                    new DocEntry("a", "Pipe the highlighted file, SMS, notification, or note into Action Garden", ""),
                    new DocEntry("a / n / p / s / r / x / w", "Cross-domain hops: App->.a/.n/.p, Contact->.s/.k.r, Pkg->X-Ray(x)/Links(l), File->Direct App(w)", "")
            ),
            new DocSection(
                    "QUICK LOOK STUDIO & 2D WIDGETS",
                    new DocEntry("Minimize & Multi-Task", "Tap Minimize on any preview to dock it at the top while you keep searching", ""),
                    new DocEntry("Edge-to-Edge Fullscreen", "Tap Fullscreen on images, videos, PDFs, or docs; tap once to hide controls", ""),
                    new DocEntry("Image & PDF Studio", "Rotate, Crop, Shrink, Jump PDF pages, Snap video frames, Edit & Save text", ""),
                    new DocEntry("2D Widget Canvas", "Long-press home -> Widgets to drag, freely resize, and layer widgets anywhere", "")
            )
    };

    private CommandDocsSheet() {
    }

    public static void show(@NonNull Context context) {
        QuickLookSheet.GlassSheet sheet = new QuickLookSheet.GlassSheet(
                context,
                context.getString(R.string.docs_sheet_title),
                context.getString(R.string.docs_sheet_subtitle));

        int dp8 = dp(context, 8);
        int dp12 = dp(context, 12);
        int dp14 = dp(context, 14);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        // Search input bar
        EditText searchInput = new EditText(context);
        searchInput.setHint(R.string.docs_search_hint);
        searchInput.setHintTextColor(0x88FFFFFF);
        searchInput.setTextColor(0xF2FFFFFF);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp14, dp(context, 10), dp14, dp(context, 10));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setCornerRadius(dp(context, 14));
        searchBg.setColor(0x26FFFFFF);
        searchBg.setStroke(dp(context, 1), 0x33FFFFFF);
        searchInput.setBackground(searchBg);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = dp(context, 10);
        searchInput.setLayoutParams(searchLp);
        container.addView(searchInput);

        // Scrollable documentation content
        ScrollView scroll = new ScrollView(context);
        int compactHeight = dp(context, 340);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactHeight));
        GradientDrawable stageBg = new GradientDrawable();
        stageBg.setCornerRadius(dp(context, 16));
        stageBg.setColor(0x1EFFFFFF);
        scroll.setBackground(stageBg);
        scroll.setPadding(dp12, dp12, dp12, dp12);

        LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        container.addView(scroll);

        Runnable rebuild = () -> renderSections(context, listContainer, searchInput.getText().toString(), sheet);
        rebuild.run();

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                rebuild.run();
            }
        });

        sheet.body.addView(container);
        sheet.enableLiveMinimize();
        sheet.enableFullscreen(scroll, compactHeight, searchInput);

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), false, () -> {
            ClipboardUtils.setClipboard(context, buildPlainTextCheatSheet());
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        });

        sheet.show();
    }

    private static void renderSections(
            @NonNull Context context,
            @NonNull LinearLayout container,
            @NonNull String rawFilter,
            @NonNull QuickLookSheet.GlassSheet sheet) {
        container.removeAllViews();
        String filter = rawFilter.trim().toLowerCase(Locale.ROOT);
        int dp4 = dp(context, 4);
        int dp8 = dp(context, 8);
        int dp10 = dp(context, 10);
        int dp12 = dp(context, 12);

        int matchCount = 0;
        for (DocSection section : SECTIONS) {
            List<DocEntry> matching = new ArrayList<>();
            boolean sectionHit = !filter.isEmpty() && section.title.toLowerCase(Locale.ROOT).contains(filter);
            for (DocEntry entry : section.entries) {
                if (filter.isEmpty()
                        || sectionHit
                        || entry.command.toLowerCase(Locale.ROOT).contains(filter)
                        || entry.summary.toLowerCase(Locale.ROOT).contains(filter)) {
                    matching.add(entry);
                }
            }
            if (matching.isEmpty()) {
                continue;
            }
            matchCount += matching.size();

            TextView header = new TextView(context);
            header.setText(section.title);
            header.setTextColor(0xB3FFFFFF);
            header.setTextSize(11f);
            header.setTypeface(Typeface.DEFAULT_BOLD);
            header.setLetterSpacing(0.08f);
            header.setPadding(dp4, matchCount == matching.size() ? dp4 : dp12, dp4, dp4);
            container.addView(header);

            for (DocEntry entry : matching) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp10, dp8, dp10, dp8);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setCornerRadius(dp(context, 12));
                rowBg.setColor(0x16FFFFFF);
                row.setBackground(rowBg);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(context, 6);
                row.setLayoutParams(rlp);

                TextView cmdView = new TextView(context);
                cmdView.setText(entry.command);
                cmdView.setTextColor(0xFFFFFFFF);
                cmdView.setTextSize(13.5f);
                cmdView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                row.addView(cmdView);

                TextView descView = new TextView(context);
                descView.setText(entry.summary);
                descView.setTextColor(0xC8FFFFFF);
                descView.setTextSize(12.5f);
                descView.setPadding(0, dp(context, 2), 0, 0);
                row.addView(descView);

                if (!entry.tryQuery.isEmpty() && context instanceof MainActivity) {
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setOnClickListener(v -> {
                        sheet.dialog.dismiss();
                        MainActivity activity = (MainActivity) context;
                        activity.searchEditText.setText(entry.tryQuery);
                        activity.searchEditText.setSelection(entry.tryQuery.length());
                        activity.searchEditText.postDelayed(() -> {
                            activity.searchEditText.requestFocus();
                            activity.showKeyboard();
                        }, 80L);
                    });
                }

                container.addView(row);
            }
        }

        if (matchCount == 0) {
            TextView empty = new TextView(context);
            empty.setText(R.string.docs_no_matches);
            empty.setTextColor(0x99FFFFFF);
            empty.setTextSize(13.5f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp12, dp(context, 32), dp12, dp(context, 32));
            container.addView(empty);
        }
    }

    @NonNull
    private static String buildPlainTextCheatSheet() {
        StringBuilder sb = new StringBuilder("KISS Extended Command Guide\n\n");
        for (DocSection s : SECTIONS) {
            sb.append("== ").append(s.title).append(" ==\n");
            for (DocEntry e : s.entries) {
                sb.append("  ").append(e.command).append(" — ").append(e.summary).append("\n");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static int dp(@NonNull Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
