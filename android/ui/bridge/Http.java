package spatch;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Spatch's names for Spotify's Retrofit annotations, so SpotifyWeb reads like ordinary Retrofit. Spotify's Retrofit
 * only recognizes its own obfuscated annotation classes, so in any source that imports these the patcher rewrites each
 * use to that class (via the S_Get, S_Headers, ... rows of tools/port/aliases.tsv) before compiling. Members and
 * defaults match Spotify's, so the rewritten source compiles unchanged.
 */
public final class Http {
    private Http() {}

    @Retention(RetentionPolicy.RUNTIME)
    public @interface GET { String value() default ""; }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface POST { String value() default ""; }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Headers { String[] value(); boolean allowUnsafeNonAsciiValues() default false; }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Path { String value(); boolean encoded() default false; }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Body {}

    @Retention(RetentionPolicy.RUNTIME)
    public @interface QueryMap { boolean encoded() default false; }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface HeaderMap { boolean allowUnsafeNonAsciiValues() default false; }
}
