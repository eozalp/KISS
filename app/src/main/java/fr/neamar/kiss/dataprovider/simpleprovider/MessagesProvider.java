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
import fr.neamar.kiss.command.MultiTokenMatcher;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.pojo.MessagePojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Log;

/**
 * Battery-friendly, 60s-cached SMS Messages provider for the `.s` command.
 * Zero background polling; queries Telephony.Sms only on demand when user types `.s`.
 */
public class MessagesProvider extends SimpleProvider<MessagePojo> {
    private static final String TAG = "MessagesProvider";
    private static final int MAX_MESSAGES = 150;
    private static final long CACHE_TTL_MS = 60_000L;

    private final WeakReference<Context> contextRef;
    private final Map<String, String> senderNameCache = new ConcurrentHashMap<>();
    private volatile List<MessagePojo> cachedMessages = Collections.emptyList();
    private volatile long lastLoadedAt = 0L;

    public MessagesProvider(@NonNull Context context) {
        this.contextRef = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void reload(ReloadFilter filter) {
        lastLoadedAt = 0L;
        cachedMessages = Collections.emptyList();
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
            MessagePojo prompt = MessagePojo.permissionPrompt(
                    context.getString(R.string.messages_permission_title),
                    context.getString(R.string.messages_permission_subtitle));
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        List<MessagePojo> messages = loadMessagesCached(context);
        if (messages.isEmpty()) {
            MessagePojo empty = MessagePojo.emptyNotice(
                    context.getString(R.string.messages_empty_title),
                    context.getString(R.string.messages_empty_subtitle));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            int relevance = 1000;
            int limit = Math.min(25, messages.size());
            for (int i = 0; i < limit; i++) {
                if (searcher.isCancelled()) return;
                MessagePojo pojo = messages.get(i);
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) return;
            }
            return;
        }

        MultiTokenMatcher matcher = new MultiTokenMatcher(trimmed);
        if (matcher.isEmpty()) {
            return;
        }
        for (MessagePojo pojo : messages) {
            if (searcher.isCancelled()) return;
            int score = matcher.matchAll(pojo.normalizedName, pojo.normalizedBody);
            if (score > 0) {
                pojo.relevance = score;
                if (!searcher.addResult(pojo)) return;
            }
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
                Telephony.Sms.READ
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

                while (cursor.moveToNext() && loaded.size() < MAX_MESSAGES) {
                    long id = idCol >= 0 ? cursor.getLong(idCol) : loaded.size();
                    String address = addrCol >= 0 && cursor.getString(addrCol) != null
                            ? cursor.getString(addrCol).trim() : "";
                    String body = bodyCol >= 0 && cursor.getString(bodyCol) != null
                            ? cursor.getString(bodyCol).trim() : "";
                    long date = dateCol >= 0 ? cursor.getLong(dateCol) : 0L;
                    boolean unread = readCol >= 0 && cursor.getInt(readCol) == 0;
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
