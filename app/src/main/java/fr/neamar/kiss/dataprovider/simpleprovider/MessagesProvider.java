package fr.neamar.kiss.dataprovider.simpleprovider;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.Telephony;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.command.OtpExtractor;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.MessagePojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Log;

/**
 * Battery-friendly, 60s-cached SMS Messages provider for the `.s` command.
 * Supports consistent `.s.` filter discovery (.s.u unread, .s.o codes, .s.l links, .s.t today,
 * .s.w week, .s.s sent), regex/glob search, and uncapped lazy pagination across your full SMS history.
 */
public class MessagesProvider extends SimpleProvider<MessagePojo> implements PaginatedProvider {
    private static final String TAG = "MessagesProvider";
    private static final int MAX_MESSAGES = 5000;
    private static final long CACHE_TTL_MS = 60_000L;

    private final WeakReference<Context> contextRef;
    private final Map<String, String> senderNameCache = new ConcurrentHashMap<>();
    private final PageCursor<MessagePojo> pageCursor = new PageCursor<>();
    private volatile List<MessagePojo> cachedMessages = Collections.emptyList();
    private volatile long lastLoadedAt = 0L;

    public MessagesProvider(@NonNull Context context) {
        this.contextRef = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void reload(ReloadFilter filter) {
        lastLoadedAt = 0L;
        cachedMessages = Collections.emptyList();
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
        Context context = contextRef.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-messages", true)) {
            return;
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            pageCursor.clear();
            MessagePojo prompt = MessagePojo.permissionPrompt(
                    context.getString(R.string.messages_permission_title),
                    context.getString(R.string.messages_permission_subtitle));
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        CommandFilter.Parsed parsed = CommandFilter.parse(query);
        if (parsed.isDiscover) {
            pageCursor.clear();
            emitFilterHelp(context, searcher);
            return;
        }

        List<MessagePojo> messages = loadMessagesCached(context);
        if (messages.isEmpty()) {
            pageCursor.clear();
            MessagePojo empty = MessagePojo.emptyNotice(
                    context.getString(R.string.messages_empty_title),
                    context.getString(R.string.messages_empty_subtitle));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        long now = System.currentTimeMillis();
        List<MessagePojo> senderMatched = new ArrayList<>();
        List<MessagePojo> bodyMatched = new ArrayList<>();
        for (MessagePojo pojo : messages) {
            if (searcher.isCancelled()) {
                return;
            }
            if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesFacet(pojo, f, now))) {
                continue;
            }
            if (!parsed.searchPart.isEmpty()) {
                String senderStr = pojo.getName() + " " + pojo.address;
                String combined = senderStr + " " + pojo.body;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedBody)) {
                    continue;
                }
                if (parsed.matchesText(senderStr, pojo.normalizedName)) {
                    senderMatched.add(pojo);
                } else {
                    bodyMatched.add(pojo);
                }
            } else {
                senderMatched.add(pojo);
            }
        }

        List<MessagePojo> matched = new ArrayList<>(senderMatched.size() + bodyMatched.size());
        matched.addAll(senderMatched);
        matched.addAll(bodyMatched);

        if ("old".equals(parsed.sortMode)) {
            matched.sort((a, b) -> Long.compare(a.timestamp, b.timestamp));
        } else if ("az".equals(parsed.sortMode)) {
            matched.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }

        if (matched.isEmpty()) {
            pageCursor.clear();
            MessagePojo empty = MessagePojo.emptyNotice(
                    context.getString(R.string.messages_empty_title),
                    context.getString(R.string.messages_empty_subtitle));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        pageCursor.emitFirstPage(matched, searcher, 1000);
    }

    private static boolean matchesFacet(@NonNull MessagePojo pojo, @NonNull String facet, long now) {
        switch (facet) {
            case "u":
            case "unread":
                return pojo.isUnread;
            case "o":
            case "otp":
            case "code":
            case "codes":
                return OtpExtractor.extract(pojo.getName(), pojo.body) != null;
            case "l":
            case "link":
            case "links":
                return CommandFilter.hasLink(pojo.body);
            case "t":
            case "today":
                return CommandFilter.isToday(pojo.timestamp, now);
            case "w":
            case "week":
                return CommandFilter.isThisWeek(pojo.timestamp, now);
            case "s":
            case "sent":
                return pojo.isSent;
            default:
                return true;
        }
    }

    private static void emitFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "s/u", ".s.u — " + context.getString(R.string.filter_unread),
                        context.getString(R.string.filter_sms_unread_desc), ".s.u ", R.drawable.ic_message),
                new CommandPojo(CommandPojo.SCHEME + "s/o", ".s.o — " + context.getString(R.string.filter_codes),
                        context.getString(R.string.filter_sms_codes_desc), ".s.o ", R.drawable.ic_smart_copy),
                new CommandPojo(CommandPojo.SCHEME + "s/l", ".s.l — " + context.getString(R.string.filter_links),
                        context.getString(R.string.filter_sms_links_desc), ".s.l ", R.drawable.ic_public),
                new CommandPojo(CommandPojo.SCHEME + "s/t", ".s.t — " + context.getString(R.string.file_filter_today),
                        context.getString(R.string.filter_sms_today_desc), ".s.t ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "s/w", ".s.w — " + context.getString(R.string.file_filter_week),
                        context.getString(R.string.filter_sms_week_desc), ".s.w ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "s/s", ".s.s — " + context.getString(R.string.filter_sent),
                        context.getString(R.string.filter_sms_sent_desc), ".s.s ", R.drawable.ic_message),
                new CommandPojo(CommandPojo.SCHEME + "s/noo", ".s.no.o — " + context.getString(R.string.filter_sms_human),
                        context.getString(R.string.filter_sms_human_desc), ".s.no.o ", R.drawable.ic_contact),
                new CommandPojo(CommandPojo.SCHEME + "s/old", ".s.old — " + context.getString(R.string.filter_sort_old),
                        context.getString(R.string.filter_sort_old_desc), ".s.old ", R.drawable.ic_history)
        };
        int rel = 1000;
        for (CommandPojo p : filters) {
            p.relevance = rel--;
            if (!searcher.addResult(p)) return;
        }
    }

    @NonNull
    private List<MessagePojo> loadMessagesCached(@NonNull Context context) {
        long now = System.currentTimeMillis();
        if (!cachedMessages.isEmpty() && (now - lastLoadedAt) < CACHE_TTL_MS) {
            return cachedMessages;
        }
        List<MessagePojo> loaded = new ArrayList<>();
        boolean canReadContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;

        String[] projection = new String[]{
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.READ,
                Telephony.Sms.TYPE
        };
        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                Telephony.Sms.DATE + " DESC")) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndex(Telephony.Sms._ID);
                int addrCol = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
                int bodyCol = cursor.getColumnIndex(Telephony.Sms.BODY);
                int dateCol = cursor.getColumnIndex(Telephony.Sms.DATE);
                int readCol = cursor.getColumnIndex(Telephony.Sms.READ);
                int typeCol = cursor.getColumnIndex(Telephony.Sms.TYPE);

                while (cursor.moveToNext() && loaded.size() < MAX_MESSAGES) {
                    long id = idCol >= 0 ? cursor.getLong(idCol) : loaded.size();
                    String address = addrCol >= 0 && cursor.getString(addrCol) != null
                            ? cursor.getString(addrCol).trim() : "";
                    String body = bodyCol >= 0 && cursor.getString(bodyCol) != null
                            ? cursor.getString(bodyCol).trim() : "";
                    long date = dateCol >= 0 ? cursor.getLong(dateCol) : 0L;
                    boolean unread = readCol >= 0 && cursor.getInt(readCol) == 0;
                    boolean sent = typeCol >= 0 && cursor.getInt(typeCol) == Telephony.Sms.MESSAGE_TYPE_SENT;
                    if (body.isEmpty() && address.isEmpty()) {
                        continue;
                    }
                    String sender = canReadContacts ? resolveSenderName(context, address) : address;
                    loaded.add(new MessagePojo(
                            MessagePojo.SCHEME + id,
                            address,
                            sender,
                            body,
                            date,
                            unread,
                            sent,
                            false,
                            false));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to query SMS messages", e);
        }

        cachedMessages = Collections.unmodifiableList(loaded);
        lastLoadedAt = now;
        return cachedMessages;
    }

    @NonNull
    private String resolveSenderName(@NonNull Context context, @NonNull String address) {
        if (address.isEmpty()) {
            return "";
        }
        String cached = senderNameCache.get(address);
        if (cached != null) {
            return cached;
        }
        String resolved = address;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address));
            try (Cursor c = context.getContentResolver().query(
                    uri, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String name = c.getString(0);
                    if (name != null && !name.trim().isEmpty()) {
                        resolved = name.trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        senderNameCache.put(address, resolved);
        return resolved;
    }
}
