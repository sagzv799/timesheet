package io.github.sagzv799.timesheet.admin;

import java.util.List;

/**
 * CSV the way spreadsheets read it (RFC 4180), and safe to open in one.
 *
 * <ul>
 *   <li>A field containing a comma, quote, or line break is wrapped in quotes, with quotes doubled.</li>
 *   <li><b>Formula injection:</b> a text field starting with {@code = + - @}, a tab or a carriage return
 *       would be run as a formula by Excel or Sheets. A project called {@code =HYPERLINK(...)} must
 *       arrive as text, so such fields get a leading apostrophe (OWASP's advice).</li>
 *   <li>Rows end with CRLF, as the RFC says and Excel expects.</li>
 * </ul>
 */
public final class CsvWriter {

    private final StringBuilder out = new StringBuilder();

    /** Text fields: quoted when needed and guarded against formulas. */
    public CsvWriter row(List<?> fields) {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(field(fields.get(i)));
        }
        out.append("\r\n");
        return this;
    }

    @Override
    public String toString() {
        return out.toString();
    }

    static String field(Object value) {
        if (value == null) {
            return "";
        }
        // Numbers are written as they are: they can't start a formula, and must stay numbers.
        String text = value instanceof Number ? value.toString() : guarded(value.toString());
        boolean needsQuotes = text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        return needsQuotes ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }

    private static String guarded(String text) {
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            return "'" + text;
        }
        return text;
    }
}
