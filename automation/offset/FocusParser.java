package local.mocha.offset;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class FocusParser {
    static final int PRIORITY_NONE = 0, PRIORITY_MEDIUM = 1, PRIORITY_HIGH = 2;
    private static final Pattern CHECKBOX = Pattern.compile(
            "^\\s*(?:[-*+]|\\d+\\.)\\s+\\[([ xX])\\]\\s*(.*)$");
    private static final Pattern HEADING = Pattern.compile("^\\s{0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern DATE_META = Pattern.compile(
            "([📅⏳🛫✅])\\s*(\\d{4}-\\d{2}-\\d{2})(?:\\s*@\\s*(\\d{4}))?");
    private static final Pattern WIKILINK = Pattern.compile("\\[\\[([^\\]|]+)(?:\\|([^\\]]+))?\\]\\]");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
    private static final Pattern PRIORITY = Pattern.compile("[⏫🔼🔽⏬]");

    static final class Task {
        final String section, text;
        final int priority, order;
        final LocalDate due, scheduled, start;
        final String dueTime, scheduledTime;

        Task(String section, String text, int priority, int order, LocalDate due, String dueTime,
                LocalDate scheduled, String scheduledTime, LocalDate start) {
            this.section = section;
            this.text = text;
            this.priority = priority;
            this.order = order;
            this.due = due;
            this.dueTime = dueTime;
            this.scheduled = scheduled;
            this.scheduledTime = scheduledTime;
            this.start = start;
        }

        boolean dated() {
            return due != null || scheduled != null || start != null;
        }

        LocalDate primaryDate() {
            if (due != null) return due;
            if (scheduled != null) return scheduled;
            return start;
        }

        boolean overdue(LocalDate today) {
            return due != null && due.isBefore(today);
        }
    }

    static final class Parsed {
        final List<Task> tasks;
        final List<String> sections;
        final String firstSection;

        Parsed(List<Task> tasks, List<String> sections, String firstSection) {
            this.tasks = Collections.unmodifiableList(tasks);
            this.sections = Collections.unmodifiableList(sections);
            this.firstSection = firstSection;
        }
    }

    private static final class Builder {
        final String section;
        final StringBuilder text;
        final int priority, order;
        LocalDate due, scheduled, start;
        String dueTime, scheduledTime;

        Builder(String section, StringBuilder text, int priority, int order) {
            this.section = section;
            this.text = text;
            this.priority = priority;
            this.order = order;
        }

        Task build() {
            return new Task(section, text.toString(), priority, order, due, dueTime,
                    scheduled, scheduledTime, start);
        }
    }

    private FocusParser() {}

    static Parsed parse(String markdown) {
        List<Task> tasks = new ArrayList<>();
        List<String> sections = new ArrayList<>();
        String firstSection = null;
        String section = "Main";
        Builder pending = null;
        int order = 0;
        boolean inFence = false;
        String[] lines = markdown.split("\\R", -1);
        for (String line : lines) {
            if (line.startsWith("\uFEFF")) line = line.substring(1);
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                pending = flush(tasks, pending);
                inFence = !inFence;
                continue;
            }
            if (inFence) continue;
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                pending = flush(tasks, pending);
                String title = cleanInline(heading.group(2)).trim();
                if (!title.isEmpty()) {
                    section = title;
                    if (firstSection == null) firstSection = title;
                    if (!sections.contains(title)) sections.add(title);
                }
                continue;
            }
            Matcher checkbox = CHECKBOX.matcher(line);
            if (checkbox.matches()) {
                pending = flush(tasks, pending);
                if (!" ".equals(checkbox.group(1))) continue;
                pending = startTask(section, checkbox.group(2), order++);
                continue;
            }
            if (trimmed.isEmpty()) {
                pending = flush(tasks, pending);
                continue;
            }
            if (pending != null && (line.startsWith("  ") || line.startsWith("\t"))) {
                String continuation = trimmed;
                if (continuation.startsWith("- ") || continuation.startsWith("* ")) {
                    continuation = continuation.substring(2).trim();
                }
                if (!continuation.isEmpty()) pending.text.append(' ').append(cleanInline(continuation));
            } else {
                pending = flush(tasks, pending);
            }
        }
        flush(tasks, pending);
        return new Parsed(tasks, sections, firstSection);
    }

    private static Builder flush(List<Task> tasks, Builder pending) {
        if (pending != null) tasks.add(pending.build());
        return null;
    }

    private static Builder startTask(String section, String body, int order) {
        int priority = PRIORITY_NONE;
        if (body.contains("⏫")) priority = PRIORITY_HIGH;
        else if (body.contains("🔼")) priority = PRIORITY_MEDIUM;
        StringBuffer cleaned = new StringBuffer();
        Matcher matcher = DATE_META.matcher(body);
        LocalDate due = null, scheduled = null, start = null;
        String dueTime = null, scheduledTime = null;
        while (matcher.find()) {
            String marker = matcher.group(1);
            LocalDate date;
            try {
                date = LocalDate.parse(matcher.group(2));
            } catch (RuntimeException ignored) {
                continue;
            }
            String time = formatTime(matcher.group(3));
            if ("📅".equals(marker)) {
                due = date;
                dueTime = time;
            } else if ("⏳".equals(marker)) {
                scheduled = date;
                scheduledTime = time;
            } else if ("🛫".equals(marker)) {
                start = date;
            }
            matcher.appendReplacement(cleaned, "");
        }
        matcher.appendTail(cleaned);
        String text = cleanInline(cleaned.toString()).replaceAll("[\\s—–-]+$", "").trim();
        if (text.isEmpty()) text = "(untitled task)";
        Builder builder = new Builder(section, new StringBuilder(text), priority, order);
        builder.due = due;
        builder.dueTime = dueTime;
        builder.scheduled = scheduled;
        builder.scheduledTime = scheduledTime;
        builder.start = start;
        return builder;
    }

    private static String formatTime(String raw) {
        if (raw == null || raw.length() != 4) return raw;
        return raw.substring(0, 2) + ":" + raw.substring(2);
    }

    private static String cleanInline(String value) {
        String text = value;
        Matcher wiki = WIKILINK.matcher(text);
        StringBuffer buffer = new StringBuffer();
        while (wiki.find()) {
            String target = wiki.group(1).trim();
            String alias = wiki.group(2);
            wiki.appendReplacement(buffer, Matcher.quoteReplacement(
                    alias != null && !alias.trim().isEmpty() ? alias.trim() : target));
        }
        wiki.appendTail(buffer);
        text = buffer.toString();
        Matcher link = LINK.matcher(text);
        buffer = new StringBuffer();
        while (link.find()) {
            link.appendReplacement(buffer, Matcher.quoteReplacement(link.group(1)));
        }
        link.appendTail(buffer);
        text = buffer.toString();
        text = PRIORITY.matcher(text).replaceAll("");
        text = text.replace("**", "").replace("__", "").replace("~~", "").replace("`", "");
        return text.replaceAll("\\s+", " ").trim();
    }
}
