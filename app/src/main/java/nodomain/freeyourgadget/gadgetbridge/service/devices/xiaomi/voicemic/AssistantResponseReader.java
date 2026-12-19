/* Copyright (C) 2026 Gadgetbridge contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.voicemic;

import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads only a Gemini response container, including unnamed views inside action cards. */
final class AssistantResponseReader {
    private static final int MAX_VIEWS = 512;
    private static final int MAX_CHARS = 4000;

    private static final Pattern LIST_PREFIX = Pattern.compile("^(?:[-*+] |[0-9]+[.)、]\\s*).*");
    private static final Pattern HEADING = Pattern.compile("^#{1,6} +.+");

    private AssistantResponseReader() {
    }

    static boolean isResponseContainer(final String name) {
        return "assistant_robin_floaty_message_content".equals(name)
                || "assistant_robin_message_content".equals(name);
    }

    static boolean isExcluded(final String name) {
        return name.startsWith("assistant_robin_message_content_actions")
                || name.contains("response_footer")
                || name.contains("progress_bar")
                || name.contains("generic_status")
                || name.contains("loading_tool")
                || name.endsWith("tool_name");
    }

    static String read(final View root) {
        if (!root.isShown()) {
            return "";
        }
        final Set<String> texts = new LinkedHashSet<>();
        final ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        int chars = 0;
        while (!pending.isEmpty() && visited++ < MAX_VIEWS && chars < MAX_CHARS) {
            final View view = pending.removeFirst();
            if (view.getVisibility() != View.VISIBLE || isExcluded(resourceName(view))) {
                continue;
            }
            if (view instanceof TextView) {
                chars += add(texts, ((TextView) view).getText());
            } else {
                // Rendered cards also expose labels through accessibility delegates on ordinary Views.
                final AccessibilityNodeInfo node = view.createAccessibilityNodeInfo();
                if (node != null) {
                    chars += add(texts, node.getText());
                    chars += add(texts, node.getContentDescription());
                    node.recycle();
                }
            }
            if (view instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) view;
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    pending.addFirst(group.getChildAt(i));
                }
            }
        }
        final String text = String.join("\n", texts);
        final int end = text.offsetByCodePoints(0, Math.min(text.codePointCount(0, text.length()), MAX_CHARS));
        return text.substring(0, end);
    }

    // S4 renders list markers reliably. Use visible brackets for section headings because
    // the watch firmware may display Markdown heading and emphasis delimiters literally.
    static String watchText(final CharSequence value) {
        if (value == null) {
            return "";
        }
        final Spanned spans = value instanceof Spanned ? (Spanned) value : null;
        final String raw = value.toString();
        final int limit = raw.offsetByCodePoints(0, Math.min(raw.codePointCount(0, raw.length()), MAX_CHARS));
        final StringBuilder result = new StringBuilder();
        boolean fenced = false;
        for (int start = 0; start < limit; ) {
            int end = raw.indexOf('\n', start);
            if (end < 0 || end > limit) {
                end = limit;
            }
            final String line = raw.substring(start, end);
            final String text = line.trim();
            if (start > 0) {
                result.append('\n');
            }
            if (text.startsWith("```")) {
                fenced = !fenced;
                result.append(line);
            } else if (fenced || text.isEmpty()) {
                result.append(line);
            } else {
                final int first = start + line.indexOf(text);
                final int last = first + text.length();
                final boolean bullet = spans != null && spans.getSpans(first, last, BulletSpan.class).length > 0;
                if (text.startsWith("• ") || text.startsWith("● ") || text.startsWith("* ")) {
                    result.append("- ").append(text.substring(2));
                } else if (bullet && !LIST_PREFIX.matcher(text).matches()) {
                    result.append("- ").append(text);
                } else if (HEADING.matcher(text).matches()) {
                    result.append('【').append(text.substring(text.indexOf(' ') + 1).trim()).append('】');
                } else if (text.length() <= 36 && text.length() > 4 && text.startsWith("**")
                        && text.indexOf("**", 2) == text.length() - 2) {
                    result.append('【').append(text, 2, text.length() - 2).append('】');
                } else if (text.length() <= 36 && raw.indexOf('\n') >= 0 && !text.startsWith("【")
                        && !LIST_PREFIX.matcher(text).matches() && isBoldLine(spans, first, last)) {
                    result.append('【').append(text).append('】');
                } else {
                    result.append(line);
                }
            }
            start = end + 1;
        }
        return result.toString().trim();
    }

    private static boolean isBoldLine(final Spanned spans, final int start, final int end) {
        if (spans != null) {
            for (final StyleSpan span : spans.getSpans(start, end, StyleSpan.class)) {
                if ((span.getStyle() & Typeface.BOLD) != 0 && spans.getSpanStart(span) <= start
                        && spans.getSpanEnd(span) >= end) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int add(final Set<String> texts, final CharSequence value) {
        if (value == null) {
            return 0;
        }
        final String text = watchText(value);
        return !text.isEmpty() && texts.add(text) ? text.length() : 0;
    }

    private static String resourceName(final View view) {
        if (view.getId() != View.NO_ID) {
            try {
                return view.getResources().getResourceEntryName(view.getId());
            } catch (final android.content.res.Resources.NotFoundException ignored) {
                // Many card descendants have dynamically generated IDs.
            }
        }
        return "";
    }
}
