package com.jeff.fieldnotes;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the original recording time from an audio file's metadata date, when it gives one. */
final class AudioDates {
    // MediaMetadataRetriever reports MP4 creation times as 20231115T103045.000Z; some files use ISO 8601.
    private static final Pattern COMPACT = Pattern.compile("^(\\d{8}T\\d{6})(?:\\.\\d+)?Z?$");
    private static final Instant EARLIEST = Instant.parse("2000-01-01T00:00:00Z");

    private AudioDates() {}

    /** The recording time, or null when the metadata has no usable full date and time. */
    static Instant parse(String metadata, Instant now) {
        if (metadata == null) return null;
        String value = metadata.strip();
        Instant parsed = null;
        try {
            Matcher compact = COMPACT.matcher(value);
            if (compact.matches()) {
                parsed = LocalDateTime.parse(compact.group(1), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
                    .toInstant(ZoneOffset.UTC);
            } else if (value.matches("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?Z$")) {
                parsed = Instant.parse(value);
            }
        } catch (DateTimeParseException error) {
            return null;
        }
        // MP4 files without a creation time report 1904 or 1970; reject those and anything in the future.
        if (parsed == null || parsed.isBefore(EARLIEST) || parsed.isAfter(now.plusSeconds(86_400))) return null;
        return parsed;
    }
}
