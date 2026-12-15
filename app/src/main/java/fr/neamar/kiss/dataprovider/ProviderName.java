package fr.neamar.kiss.dataprovider;

public enum ProviderName {
    APPS(true, "app"),
    CONTACTS(true, "contacts"),
    SHORTCUTS(true, "shortcuts"),
    CALCULATOR(false, "calculator"),
    TIMER(false, "timer"),
    PHONE(false, "phone"),
    SEARCH(false, "search"),
    SETTINGS(false, "settings"),
    TAGS(false, "tags"),
    HELP(false, "help"),
    FILES(false, "files"),
    NOTIFICATIONS(false, "notifications-search"),
    CALENDAR(false, "calendar"),
    CLIPBOARD(false, "clipboard-actions"),
    MEDIA(false, "media-control"),
    NOTES(false, "notes"),
    MESSAGES(false, "messages"),
    APP_CONTROL(false, "app-control"),
    CUSTOM_VERBS(false, "custom-verbs"),
    CONTACTS_CMD(false, "contacts-cmd"),
    DEVICE_NERVES(false, "device-nerves"),
    APP_ACTIONS(false, "app-actions"),
    BOOKS(false, "books");

    final boolean isService;
    final String settingName;

    ProviderName(boolean isService, String settingName) {
        this.isService = isService;
        this.settingName = settingName;
    }

    public boolean isService() {
        return isService;
    }

    public String getSettingName() {
        return settingName;
    }

}
