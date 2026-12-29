package com.github.maoyingshi.osc.tv.playback.vod;

import com.github.maoyingshi.osc.tv.bean.Flag;
import com.github.maoyingshi.osc.tv.bean.Vod;

import java.net.UnknownHostException;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** A single foreground click. Only the main thread adds and consumes candidates. */
public final class VodDetailRecovery {
    private static final int MAX_DETAILS = 3;
    private record Identity(String site, String id) {}

    private final String title;
    private final String year;
    private final ArrayDeque<Vod> pending = new ArrayDeque<>();
    private final Set<Identity> seen = new HashSet<>();
    private final Set<String> offeredYears = new HashSet<>();
    private int attempts;

    public VodDetailRecovery(String title, String year, String site, String id) {
        this.title = title == null ? "" : title.trim();
        this.year = year == null ? "" : year.trim();
        seen.add(new Identity(site, id));
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    public boolean matches(Vod item) {
        if (item == null || item.isAction() || item.isFolder() || title.isEmpty()) return false;
        if (!title.equals(text(item.getName()))) return false;
        String other = text(item.getYear());
        return year.isEmpty() || other.isEmpty() || year.equals(other);
    }

    // A favourite/history entry (collect flag, episode mark) is not
    // exempt from recovery: the mark stays in the intent and the
    // recovered detail re-selects that episode by name. Only an
    // explicit playId (direct episode link) keeps the stop page.
    public static boolean canSearch(boolean auto, boolean changeable, String title, String playId, String mark) {
        return auto && changeable && !text(title).isEmpty() && text(playId).isEmpty();
    }

    /** Original year unknown: probing must wait for every search so
     *  same-title candidates from different years are all visible
     *  before one is accepted (see {@link #accepts}). */
    public boolean needsYearDisambiguation() {
        return year.isEmpty();
    }

    public boolean accepts(Vod candidate, Vod detail) {
        if (!matches(detail)) return false;
        String expected = text(candidate.getYear());
        String actual = text(detail.getYear());
        if (!expected.isEmpty() && !actual.isEmpty() && !expected.equals(actual)) return false;
        if (!year.isEmpty()) {
            // Known year: at least one of candidate/detail must
            // actually carry it. Both empty is unverifiable and
            // used to switch to a same-title different-year work.
            if (!year.equals(expected) && !year.equals(actual)) return false;
        } else if (offeredYears.size() > 1) {
            // Unknown year but the searches surfaced the same title
            // from several years: picking the first would be a coin
            // flip between different works. Stay on the stop page.
            return false;
        }
        return prepareMedia(detail);
    }

    public boolean offer(Vod item) {
        // Queue more than MAX_DETAILS: attempts only count probes,
        // and an early wrong-year candidate must not evict a later
        // correct one from the queue before it is even seen.
        if (pending.size() >= MAX_DETAILS * 3 || !matches(item)) return false;
        if (item.getSiteKey().isEmpty() || item.getId().isEmpty() || !item.getPlayId().isEmpty()) return false;
        if (!seen.add(new Identity(item.getSiteKey(), item.getId()))) return false;
        String offered = text(item.getYear());
        if (!offered.isEmpty()) offeredYears.add(offered);
        return pending.offer(item);
    }

    public Vod next() {
        if (attempts >= MAX_DETAILS) return null;
        Vod next = pending.poll();
        if (next != null) attempts++;
        return next;
    }

    public boolean exhausted() {
        return attempts >= MAX_DETAILS;
    }

    // Only normalize ordinary VOD. Explicit selections must keep their original indices.
    public static boolean prepareMedia(Vod item) {
        if (item == null) return false;
        var playable = new java.util.ArrayList<Flag>();
        for (Flag flag : item.getFlags()) {
            if (flag == null || flag.getEpisodes() == null) continue;
            flag.getEpisodes().removeIf(episode -> episode == null || episode.getUrl().trim().isEmpty());
            if (!flag.getEpisodes().isEmpty()) playable.add(flag);
        }
        if (playable.size() != item.getFlags().size()) item.setFlags(playable);
        return !playable.isEmpty();
    }

    public static boolean isCodecSurfaceFailure(Throwable error) {
        for (int depth = 0; error != null && depth < 12; depth++, error = error.getCause()) {
            if (!(error instanceof IllegalArgumentException)) continue;
            for (StackTraceElement frame : error.getStackTrace()) {
                if (!"android.media.MediaCodec".equals(frame.getClassName())) continue;
                String method = frame.getMethodName();
                if ("native_setSurface".equals(method) || "setOutputSurface".equals(method)) return true;
            }
        }
        return false;
    }

    public static boolean isDns(Throwable error) {
        for (int depth = 0; error != null && depth < 12; depth++, error = error.getCause()) {
            if (error instanceof UnknownHostException || isDns(error.getMessage())) return true;
        }
        return false;
    }

    public static boolean isDns(String message) {
        return message != null && (message.contains("NameResolutionError")
                || message.contains("UnknownHostException") || message.contains("Failed to resolve")
                || message.contains("Unable to resolve host"));
    }
}
