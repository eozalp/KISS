package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.database.Cursor;
import android.provider.CallLog;
import android.text.TextUtils;
import android.text.format.DateUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.dataprovider.ContactsProvider;
import fr.neamar.kiss.normalizer.PhoneNormalizer;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.ContactsPojo;
import fr.neamar.kiss.pojo.PhonePojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.FileSearchMatcher;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;

/**
 * Unified .k / .contact domain provider for Contacts & Call Log.
 *
 * Supports:
 * - .k.            -> filter discovery (.k.f, .k.r, .k.m, .k.az)
 * - .k / .k <text> -> all contacts (glob/regex search, lazy paginated)
 * - .k.f           -> starred / favorite contacts
 * - .k.r           -> recent calls from Call Log
 * - .k.m           -> missed calls from Call Log
 * - .k.p           -> contacts with phone numbers
 * - .k.az / .k.old -> alphabetical A-Z / Z-A or oldest calls first
 */
public class ContactsCommandProvider extends SearchProvider implements PaginatedProvider {
    private static final String TAG = "ContactsCmdProvider";
    private static final int PAGE_SIZE = 40;
    private static final int MAX_CALL_LOG_SCAN = 250;

    private final Context context;
    @Nullable
    private volatile PageCursor<Pojo> activeCursor;

    public ContactsCommandProvider(@NonNull Context context) {
        super(context);
        this.context = context.getApplicationContext();
    }

    @Override
    public boolean hasMorePages() {
        PageCursor<Pojo> cursor = activeCursor;
        return cursor != null && cursor.hasMore();
    }

    @Override
    @NonNull
    public List<Pojo> loadNextPage() {
        PageCursor<Pojo> cursor = activeCursor;
        if (cursor == null || !cursor.hasMore()) {
            return Collections.emptyList();
        }
        return cursor.nextPage();
    }

    @Override
    public void resetPagination() {
        activeCursor = null;
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        activeCursor = null;
        String safeQuery = query == null ? "" : query.trim();
        CommandFilter filter = CommandFilter.parse(safeQuery);

        if (filter.isDiscovery) {
            emitFilterDiscovery(searcher);
            return;
        }

        boolean wantsCallLog = filter.hasInclude("r", "recent", "m", "missed");
        if (wantsCallLog) {
            handleCallLog(filter, searcher);
        } else {
            handleContacts(filter, searcher);
        }
    }

    private void emitFilterDiscovery(@NonNull Searcher searcher) {
        int rel = 1000;
        CommandPojo[] items = new CommandPojo[]{
                new CommandPojo(
                        CommandPojo.SCHEME + "contacts/filter/f",
                        ".k.f — " + context.getString(R.string.filter_contacts_fav),
                        context.getString(R.string.filter_contacts_fav_desc),
                        ".k.f ",
                        R.drawable.ic_phone
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "contacts/filter/r",
                        ".k.r — " + context.getString(R.string.filter_contacts_recent),
                        context.getString(R.string.filter_contacts_recent_desc),
                        ".k.r ",
                        R.drawable.ic_phone
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "contacts/filter/m",
                        ".k.m — " + context.getString(R.string.filter_contacts_missed),
                        context.getString(R.string.filter_contacts_missed_desc),
                        ".k.m ",
                        R.drawable.ic_phone
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "contacts/filter/az",
                        ".k.az — " + context.getString(R.string.filter_contacts_az),
                        context.getString(R.string.filter_contacts_az_desc),
                        ".k.az ",
                        R.drawable.ic_search
                )
        };
        for (CommandPojo item : items) {
            item.relevance = rel--;
            if (!searcher.addResult(item)) {
                return;
            }
        }
    }

    private void handleContacts(@NonNull CommandFilter filter, @NonNull Searcher searcher) {
        if (!Permission.checkPermission(context, Permission.PERMISSION_READ_CONTACTS)) {
            CommandPojo perm = new CommandPojo(
                    CommandPojo.SCHEME + "contacts/permission",
                    context.getString(R.string.contacts_permission_title),
                    context.getString(R.string.contacts_permission_desc),
                    "",
                    R.drawable.ic_phone,
                    "permission:contacts"
            );
            perm.relevance = 1000;
            searcher.addResult(perm);
            return;
        }

        ContactsProvider contactsProvider = KissApplication.getApplication(context)
                .getDataHandler().getContactsProvider();
        List<ContactsPojo> all = contactsProvider != null ? contactsProvider.getPojos() : Collections.emptyList();

        FileSearchMatcher matcher = filter.textQuery.isEmpty() ? null : FileSearchMatcher.compile(filter.textQuery);
        List<ContactsPojo> matched = new ArrayList<>();

        for (ContactsPojo c : all) {
            if (searcher.isCancelled()) {
                return;
            }
            if (!filter.matchesAllFacets(f -> matchesContactFacet(c, f))) {
                continue;
            }
            if (matcher != null) {
                boolean hit = matcher.matches(c.getName())
                        || (!TextUtils.isEmpty(c.phone) && matcher.matches(c.phone))
                        || (!TextUtils.isEmpty(c.getNickname()) && matcher.matches(c.getNickname()));
                if (!hit) {
                    continue;
                }
            }
            matched.add(c);
        }

        if (filter.sortMode == CommandFilter.SortMode.OLDEST) {
            Collections.sort(matched, (a, b) -> b.getName().compareToIgnoreCase(a.getName()));
        } else if (filter.sortMode == CommandFilter.SortMode.ALPHA) {
            Collections.sort(matched, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        } else {
            // Default: starred first, then A-Z
            Collections.sort(matched, (a, b) -> {
                if (a.starred != b.starred) {
                    return a.starred ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            });
        }

        List<Pojo> pojos = new ArrayList<>(matched.size());
        int rel = 10000;
        for (ContactsPojo c : matched) {
            c.relevance = rel--;
            pojos.add(c);
        }

        PageCursor<Pojo> cursor = new PageCursor<>(pojos, PAGE_SIZE);
        activeCursor = cursor;
        for (Pojo pojo : cursor.nextPage()) {
            if (searcher.isCancelled() || !searcher.addResult(pojo)) {
                return;
            }
        }
    }

    private void handleCallLog(@NonNull CommandFilter filter, @NonNull Searcher searcher) {
        if (!Permission.checkPermission(context, Permission.PERMISSION_READ_CALL_LOG)) {
            CommandPojo perm = new CommandPojo(
                    CommandPojo.SCHEME + "calllog/permission",
                    context.getString(R.string.call_log_permission_title),
                    context.getString(R.string.call_log_permission_desc),
                    "",
                    R.drawable.ic_phone,
                    "permission:call_log"
            );
            perm.relevance = 1000;
            searcher.addResult(perm);
            return;
        }

        // Build quick lookup from normalized phone -> ContactsPojo so known contacts keep avatars & quick actions
        Map<String, ContactsPojo> phoneToContact = new HashMap<>();
        ContactsProvider contactsProvider = KissApplication.getApplication(context)
                .getDataHandler().getContactsProvider();
        if (contactsProvider != null) {
            for (ContactsPojo c : contactsProvider.getPojos()) {
                if (c.normalizedPhone != null && !c.normalizedPhone.isEmpty()) {
                    phoneToContact.put(c.normalizedPhone.toString(), c);
                }
            }
        }

        boolean missedOnly = filter.hasInclude("m", "missed");
        FileSearchMatcher matcher = filter.textQuery.isEmpty() ? null : FileSearchMatcher.compile(filter.textQuery);
        String sortOrder = filter.sortMode == CommandFilter.SortMode.OLDEST
                ? CallLog.Calls.DATE + " ASC"
                : CallLog.Calls.DATE + " DESC";

        List<Pojo> results = new ArrayList<>();
        Set<String> seenNumbers = new HashSet<>();

        String[] projection = new String[]{
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
        };

        try (Cursor c = context.getContentResolver().query(
                CallLog.Calls.CONTENT_URI,
                projection,
                missedOnly ? CallLog.Calls.TYPE + " = ?" : null,
                missedOnly ? new String[]{String.valueOf(CallLog.Calls.MISSED_TYPE)} : null,
                sortOrder)) {
            if (c != null) {
                int idxNumber = c.getColumnIndexOrThrow(CallLog.Calls.NUMBER);
                int idxName = c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME);
                int idxType = c.getColumnIndexOrThrow(CallLog.Calls.TYPE);
                int idxDate = c.getColumnIndexOrThrow(CallLog.Calls.DATE);
                int scanned = 0;

                while (c.moveToNext() && scanned < MAX_CALL_LOG_SCAN) {
                    if (searcher.isCancelled()) {
                        return;
                    }
                    scanned++;
                    String number = c.getString(idxNumber);
                    if (TextUtils.isEmpty(number)) {
                        continue;
                    }
                    String cachedName = c.getString(idxName);
                    int type = c.getInt(idxType);
                    long date = c.getLong(idxDate);

                    String normKey = PhoneNormalizer.normalizeWithResult(number).toString();
                    if (!seenNumbers.add(normKey + "|" + type)) {
                        continue;
                    }

                    ContactsPojo matchedContact = phoneToContact.get(normKey);
                    String displayName = !TextUtils.isEmpty(cachedName)
                            ? cachedName
                            : (matchedContact != null ? matchedContact.getName() : number);

                    if (matcher != null && !matcher.matches(displayName) && !matcher.matches(number)) {
                        continue;
                    }

                    String typeLabel = formatCallType(type);
                    CharSequence relTime = DateUtils.getRelativeTimeSpanString(
                            date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                            DateUtils.FORMAT_ABBREV_RELATIVE);

                    if (matchedContact != null) {
                        results.add(matchedContact);
                    } else {
                        String id = "phone://calllog/" + scanned + "/" + normKey;
                        PhonePojo phonePojo = new PhonePojo(id, "phone://" + number, number, "phone://calllog");
                        phonePojo.setName(displayName + " (" + typeLabel + " · " + relTime + ")");
                        results.add(phonePojo);
                    }
                }
            }
        } catch (SecurityException | IllegalArgumentException e) {
            Log.w(TAG, "Unable to read call log", e);
        }

        if (filter.sortMode == CommandFilter.SortMode.ALPHA) {
            Collections.sort(results, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }

        int rel = 10000;
        for (Pojo p : results) {
            p.relevance = rel--;
        }

        PageCursor<Pojo> cursor = new PageCursor<>(results, PAGE_SIZE);
        activeCursor = cursor;
        for (Pojo pojo : cursor.nextPage()) {
            if (searcher.isCancelled() || !searcher.addResult(pojo)) {
                return;
            }
        }
    }

    private boolean matchesContactFacet(@NonNull ContactsPojo c, @NonNull String facet) {
        switch (facet.toLowerCase(Locale.ROOT)) {
            case "f":
            case "fav":
            case "starred":
                return c.starred;
            case "p":
            case "phone":
                return !TextUtils.isEmpty(c.phone);
            case "im":
                return c.getContactData() != null;
            default:
                return true;
        }
    }

    @NonNull
    private String formatCallType(int type) {
        switch (type) {
            case CallLog.Calls.MISSED_TYPE:
                return context.getString(R.string.call_type_missed);
            case CallLog.Calls.OUTGOING_TYPE:
                return context.getString(R.string.call_type_outgoing);
            case CallLog.Calls.INCOMING_TYPE:
                return context.getString(R.string.call_type_incoming);
            case CallLog.Calls.REJECTED_TYPE:
                return context.getString(R.string.call_type_rejected);
            default:
                return context.getString(R.string.call_type_recent);
        }
    }
}
