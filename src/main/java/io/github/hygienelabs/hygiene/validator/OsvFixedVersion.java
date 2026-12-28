package io.github.hygienelabs.hygiene.validator;

import org.apache.maven.artifact.versioning.ComparableVersion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

// Only suggest a version explicitly marked fixed for this Maven package and affected range.
final class OsvFixedVersion {

    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+~-]{0,127}");

    private OsvFixedVersion() {}

    private record Version(String text, ComparableVersion order) implements Comparable<Version> {
        @Override
        public int compareTo(Version other) {
            return order.compareTo(other.order);
        }
    }

    private record Event(String kind, Version version) {}

    private record Interval(Version start, Version end, boolean fixed, Version limit) {
        boolean contains(Version version) {
            return (start == null || version.compareTo(start) >= 0)
                    && (limit == null || version.compareTo(limit) < 0)
                    && (end == null || version.compareTo(end) < 0 || (!fixed && version.compareTo(end) == 0));
        }

        Version fixedAt() {
            return fixed && (limit == null || end.compareTo(limit) <= 0) ? end : null;
        }
    }

    static String find(Object affected, OsvClient.Package pkg) {
        Version current = version(pkg.version());
        if (current == null || !(affected instanceof List<?> entries)) return null;

        List<Interval> intervals = new ArrayList<>();
        List<Version> explicit = new ArrayList<>();
        for (Object value : entries) {
            if (!(value instanceof Map<?, ?> entry) || !(entry.get("package") instanceof Map<?, ?> name)
                    || !"Maven".equals(name.get("ecosystem")) || !pkg.name().equals(name.get("name"))) continue;

            List<Version> versions = new ArrayList<>();
            if (entry.get("versions") instanceof List<?> listed) {
                for (Object item : listed) {
                    Version v = version(item);
                    if (v != null) versions.add(v);
                }
            }
            explicit.addAll(versions);

            List<Interval> ranges = new ArrayList<>();
            if (entry.get("ranges") instanceof List<?> listed) {
                for (Object item : listed) {
                    if (!(item instanceof Map<?, ?> range) || !"ECOSYSTEM".equals(range.get("type"))) continue;
                    List<Interval> parsed = intervals(range.get("events"));
                    if (parsed == null) return null;
                    ranges.addAll(parsed);
                }
            }
            // A listed affected version without a comparable matching range has no known fix.
            if (versions.stream().anyMatch(v -> v.compareTo(current) == 0)
                    && ranges.stream().noneMatch(r -> r.contains(current))) return null;
            intervals.addAll(ranges);
        }

        Version candidate = null;
        for (Interval interval : intervals) {
            if (!interval.contains(current)) continue;
            Version fix = interval.fixedAt();
            if (fix == null) return null;
            if (candidate == null || fix.compareTo(candidate) > 0) candidate = fix;
        }
        if (candidate == null) return null;
        // Another affected range or an explicit affected version may contradict the proposed fix.
        for (Interval interval : intervals) {
            if (interval.contains(candidate)) return null;
        }
        for (Version listed : explicit) {
            if (listed.compareTo(candidate) == 0) return null;
        }
        return candidate.text();
    }

    private static Version version(Object value) {
        if (!(value instanceof String text) || !VERSION.matcher(text).matches()) return null;
        return new Version(text, new ComparableVersion(text));
    }

    // OSV version timelines use inclusive introduced / last_affected and exclusive fixed / limit.
    // Events need not be given in order. An introduced value of "0" sorts before every version.
    // A limit bounds the scope but is not evidence of a fix.
    private static List<Interval> intervals(Object value) {
        if (!(value instanceof List<?> listed) || listed.isEmpty()) return null;
        List<Event> events = new ArrayList<>();
        Version limit = null;
        boolean unbounded = false;
        boolean hasFixed = false;
        boolean hasLastAffected = false;
        for (Object item : listed) {
            if (!(item instanceof Map<?, ?> event) || event.size() != 1
                    || !(event.keySet().iterator().next() instanceof String kind)) return null;
            Object raw = event.get(kind);
            if ("limit".equals(kind)) {
                if ("*".equals(raw)) {
                    unbounded = true;
                } else {
                    Version v = version(raw);
                    if (v == null) return null;
                    if (limit == null || v.compareTo(limit) > 0) limit = v;
                }
                continue;
            }
            if (!List.of("introduced", "fixed", "last_affected").contains(kind)) return null;
            boolean beginning = "introduced".equals(kind) && "0".equals(raw);
            Version v = beginning ? null : version(raw);
            if (!beginning && v == null) return null;
            events.add(new Event(kind, v));
            hasFixed |= "fixed".equals(kind);
            hasLastAffected |= "last_affected".equals(kind);
        }
        if (events.isEmpty() || (hasFixed && hasLastAffected)) return null;
        if (unbounded) limit = null;

        events.sort(Comparator.comparing(Event::version, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(e -> "introduced".equals(e.kind()) ? 1 : 0));
        List<Interval> intervals = new ArrayList<>();
        boolean open = false;
        Version start = null;
        for (Event event : events) {
            if ("introduced".equals(event.kind())) {
                if (open) return null;
                open = true;
                start = event.version();
            } else {
                if (!open) return null;
                boolean fixed = "fixed".equals(event.kind());
                if (fixed && start != null && event.version().compareTo(start) <= 0) return null;
                intervals.add(new Interval(start, event.version(), fixed, limit));
                open = false;
            }
        }
        if (open) intervals.add(new Interval(start, null, false, limit));
        return intervals;
    }
}
