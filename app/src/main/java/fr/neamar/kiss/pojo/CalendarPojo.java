package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class CalendarPojo extends Pojo {
    public static final String SCHEME = "cal://";

    public final long eventId;
    @NonNull
    public final String location;
    @NonNull
    public final String description;
    public final long beginMillis;
    public final long endMillis;
    public final boolean allDay;
    public final int calendarColor;
    public final boolean isPermissionPrompt;
    public final boolean isCreateEvent;
    public final boolean isEmptyNotice;
    @NonNull
    public final String createTitle;
    @NonNull
    public final StringNormalizer.Result normalizedLocation;
    @NonNull
    public final StringNormalizer.Result normalizedDescription;

    public CalendarPojo(
            @NonNull String id,
            long eventId,
            @NonNull String title,
            @NonNull String location,
            @NonNull String description,
            long beginMillis,
            long endMillis,
            boolean allDay,
            int calendarColor,
            boolean isPermissionPrompt,
            boolean isCreateEvent,
            boolean isEmptyNotice,
            @NonNull String createTitle) {
        super(id);
        setName(title);
        this.eventId = eventId;
        this.location = location;
        this.description = description;
        this.beginMillis = beginMillis;
        this.endMillis = endMillis;
        this.allDay = allDay;
        this.calendarColor = calendarColor;
        this.isPermissionPrompt = isPermissionPrompt;
        this.isCreateEvent = isCreateEvent;
        this.isEmptyNotice = isEmptyNotice;
        this.createTitle = createTitle;
        this.normalizedLocation = StringNormalizer.normalizeWithResult(location, false);
        this.normalizedDescription = StringNormalizer.normalizeWithResult(description, false);
    }

    public static CalendarPojo permissionPrompt(@NonNull String title, @NonNull String subtitle) {
        return new CalendarPojo(
                SCHEME + "__permission__", 0L, title, subtitle, "", 0L, 0L,
                false, 0, true, false, false, ""
        );
    }

    public static CalendarPojo createEventPrompt(@NonNull String label, @NonNull String eventTitle, @NonNull String subtitle) {
        return new CalendarPojo(
                SCHEME + "__create__/" + eventTitle, 0L, label, subtitle, "", 0L, 0L,
                false, 0, false, true, false, eventTitle
        );
    }

    public static CalendarPojo emptyNotice(@NonNull String title) {
        return new CalendarPojo(
                SCHEME + "__empty__", 0L, title, "", "", 0L, 0L,
                false, 0, false, false, true, ""
        );
    }
}
