package com.chromium.agent;
import java.util.ArrayList;
import java.util.List;
/** Small RFC-4180-compatible CSV codec with quoted commas, escaped quotes and multiline fields. */
        public final class CsvCodec {
    private CsvCodec() {
    }
    public static List<List<String>> parse(String csv)throws Exception {
        ArrayList<List<String>> rows = new ArrayList<>();
        ArrayList<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i<csv.length(); i++) {
            char ch = csv.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i+1<csv.length() && csv.charAt(i+1) == '"') {
                        field.append('"');
                        i++;
                    }
                    else quoted = false;
                } else field.append(ch);
            } else if (ch == '"' && field.length() == 0)quoted = true;
            else if (ch == ',') {
                row.add(field.toString());
                field.setLength(0);
            }
            else if (ch == '\n' || ch == '\r') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                if (ch == '\r' && i+1<csv.length() && csv.charAt(i+1) == '\n')i++;
            } else field.append(ch);
        }
        if (quoted)throw new Exception("CSV contains an unclosed quoted field.");
        if (field.length()>0 || !row.isEmpty() || rows.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
    public static String encode(List<List<String>> rows) {
        StringBuilder out = new StringBuilder();
        for (List<String> row:rows) {
            for (int i = 0; i<row.size(); i++) {
                if (i>0)out.append(',');
                String value = row.get(i) == null ? "":row.get(i);
                if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0
                        || value.indexOf('\r') >= 0)
                        out.append('"').append(value.replace("\"", "\"\"")).append('"');
                else out.append(value);
            }
            out.append("\r\n");
        }
        return out.toString();
    }
}
