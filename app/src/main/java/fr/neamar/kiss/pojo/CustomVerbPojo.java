package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.command.CustomVerb;

public class CustomVerbPojo extends Pojo {
    public static final String SCHEME = "verb://";

    @NonNull
    public final CustomVerb verb;
    @NonNull
    public final String query;
    @NonNull
    public final String subtitle;

    public CustomVerbPojo(@NonNull CustomVerb verb, @NonNull String query, @NonNull String subtitle) {
        super(SCHEME + verb.trigger + "/" + query);
        setName("." + verb.trigger + (query.isEmpty() ? "" : " " + query));
        this.verb = verb;
        this.query = query;
        this.subtitle = subtitle;
    }
}
