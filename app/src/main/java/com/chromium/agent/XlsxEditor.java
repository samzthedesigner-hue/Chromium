package com.chromium.agent;
import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
/** Edits existing XLSX cells while retaining all other OOXML parts, including embedded drawings/images. */
        public final class XlsxEditor {
    private XlsxEditor() {
    }
    public static File setCell(Context context, File source, String sheetName, String cellRef,
            String value, String valueType)throws Exception {
        if (sheetName == null || sheetName.trim().isEmpty())throw new Exception(
                "Provide a worksheet name.");
        if (cellRef == null || !cellRef.matches("[A-Z]{1,3}[1-9][0-9]{0,6}"))throw new Exception(
                "Cell must be an A1-style reference such as B4.");
        if (value == null || value.length()>10000)throw new Exception(
                "Cell value is limited to 10,000 characters.");
        for (int i = 0; i<value.length(); i++) {
            char ch = value.charAt(i);
            if (ch<0x20 && ch != '\n' && ch != '\r' && ch != '\t')throw new Exception(
                    "Cell text contains an invalid XML control character.");
        }
        String type = valueType == null ? "text":valueType.toLowerCase(java.util.Locale.US);
        if (!type.equals("text") && !type.equals("number") && !type.equals("blank"))throw new
                Exception("Cell value_type must be text, number or blank.");
        if ("number".equals(type)) {
            double numeric = Double.parseDouble(value);
            if (!Double.isFinite(numeric))throw new Exception("Numeric cell value must be finite.");
        }
        String sheetPath = resolveSheet(source, sheetName);
        File output = File.createTempFile("chromium-xlsx-", ".xlsx", context.getCacheDir());
        boolean changed = false;
        try(ZipInputStream input = new ZipInputStream(new FileInputStream(source));
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(output))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                byte[] content = readEntry(input, 50*1024*1024);
                if (sheetPath.equals(entry.getName())) {
                    String xml = new String(content, "UTF-8");
                    String updated = replaceCell(xml, cellRef, value, type);
                    content = updated.getBytes("UTF-8");
                    changed = true;
                }
                ZipEntry copy = new ZipEntry(entry.getName());
                if (entry.getTime() >= 0)copy.setTime(entry.getTime());
                zip.putNextEntry(copy);
                zip.write(content);
                zip.closeEntry();
                input.closeEntry();
            }
        } catch (Exception e) {
            output.delete();
            throw e;
        }
        if (!changed) {
            output.delete();
            throw new Exception("Worksheet XML was not found in the XLSX package.");
        }
        return output;
    }
    public static String readSheet(File source, String sheetName)throws Exception {
        String path = resolveSheet(source, sheetName), xml = zipText(source, path, 10*1024*1024);
        java.util.ArrayList<String> shared = new java.util.ArrayList<>();
        try {
            String sharedXml = zipText(source, "xl/sharedStrings.xml", 10*1024*1024);
            Matcher items = Pattern.compile("<si\\b[^>]*>(.*?)</si>", Pattern.DOTALL).matcher(
                    sharedXml);
            while (items.find()) {
                StringBuilder value = new StringBuilder();
                Matcher parts = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(
                        items.group(1));
                while (parts.find())value.append(xmlDecode(parts.group(1)));
                shared.add(value.toString());
            }
        } catch (Exception ignored) {
        }
        org.json.JSONArray rows = new org.json.JSONArray();
        Matcher rowMatcher = Pattern.compile("<row\\b([^>]*)>(.*?)</row>", Pattern.DOTALL).matcher(
                xml);
        int rowCount = 0;
        while (rowMatcher.find() && rowCount<200) {
            org.json.JSONArray row = new org.json.JSONArray();
            java.util.TreeMap<Integer, String> cells = new java.util.TreeMap<>();
            Matcher cellMatcher = Pattern.compile("<c\\b([^>]*?)(?:>(.*?)</c>|/>)", Pattern.DOTALL)
                    .matcher(rowMatcher.group(2));
            while (cellMatcher.find()) {
                String attrs = cellMatcher.group(1), body = cellMatcher.group(2) == null ? ""
                        :cellMatcher.group(2);
                String ref = attribute(attrs, "r");
                int col = columnNumber(ref);
                if (col<0 || col >= 40)continue;
                String type = attribute(attrs, "t"), value = "";
                if ("inlineStr".equals(type)) {
                    Matcher text = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(body);
                    StringBuilder b = new StringBuilder();
                    while (text.find())b.append(xmlDecode(text.group(1)));
                    value = b.toString();
                }
                else {
                    Matcher v = Pattern.compile("<v[^>]*>(.*?)</v>", Pattern.DOTALL).matcher(body);
                    if (v.find()) {
                        value = xmlDecode(v.group(1));
                        if ("s".equals(type)) {
                            try {
                                value = shared.get(Integer.parseInt(value));
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
                cells.put(col, value);
            }
            int max = cells.isEmpty() ? -1:cells.lastKey();
            for (int col = 0; col <= max; col++)row.put(cells.containsKey(col) ? cells.get(col):"");
            rows.put(row);
            rowCount++;
        }
        return rows.toString(2)+(rowCount >= 200 ? "\n[Showing first 200 rows and 40 columns.]":"");
    }
    private static int columnNumber(String ref) {
        if (ref == null || ref.isEmpty())return -1;
        int value = 0;
        for (int i = 0; i<ref.length() && Character.isLetter(ref.charAt(i)); i++)value = value*26+(
                Character.toUpperCase(ref.charAt(i))-'A'+1);
        return value-1;
    }
    private static String resolveSheet(File file, String sheetName)throws Exception {
        String workbook = zipText(file, "xl/workbook.xml", 5*1024*1024);
        String rels = zipText(file, "xl/_rels/workbook.xml.rels", 5*1024*1024);
        Matcher sheets = Pattern.compile("<sheet\\b([^>]*)/?>", Pattern.DOTALL).matcher(workbook);
        String relationship = null;
        while (sheets.find()) {
            String attrs = sheets.group(1);
            if (sheetName.equals(xmlDecode(attribute(attrs, "name")))) {
                relationship = attribute(attrs, "r:id");
                break;
            }
        }
        if (relationship == null)throw new Exception("Worksheet not found: "+sheetName);
        Matcher links = Pattern.compile("<Relationship\\b([^>]*)/?>", Pattern.DOTALL).matcher(rels);
        while (links.find()) {
            String attrs = links.group(1);
            if (relationship.equals(attribute(attrs, "Id"))) {
                String target = xmlDecode(attribute(attrs, "Target"));
                if (target.startsWith("/"))return target.substring(1);
                if (target.startsWith("xl/"))return target;
                return "xl/"+target;
            }
        }
        throw new Exception("Worksheet relationship was not found.");
    }
    static String replaceCell(String xml, String reference, String value, String type)throws
            Exception {
        Pattern cells = Pattern.compile("<c\\b([^>]*?)(?:>(.*?)</c>|/>)", Pattern.DOTALL);
        Matcher matcher = cells.matcher(xml);
        StringBuffer out = new StringBuffer();
        boolean found = false;
        while (matcher.find()) {
            String attrs = matcher.group(1);
            if (!reference.equals(attribute(attrs, "r"))) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
                continue;
            }
            found = true;
            String kept = attrs.replaceAll("\\s+t=[\\\"'][^\\\"']*[\\\"']", "");
            String replacement;
            if ("blank".equals(type))replacement = "<c"+kept+"/>";
            else if ("number".equals(type))replacement = "<c"+kept+" t=\"n\"><v>"+value+"</v></c>";
            else replacement = "<c"+kept+" t=\"inlineStr\"><is><t xml:space=\"preserve\">"+xmlEscape
                    (value)+"</t></is></c>";
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        if (!found)throw new Exception("Cell "+reference+(
                " does not exist in this worksheet; create the cell in a spre" +
                "adsheet editor first."));
        return out.toString();
    }
    private static String zipText(File file, String target, int max)throws Exception {
        try(ZipInputStream input = new ZipInputStream(new FileInputStream(file))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null)if (target.equals(entry.getName()))return
                    new String(readEntry(input, max), "UTF-8");
        }
        throw new Exception("Required XLSX package part is missing: "+target);
    }
    private static byte[] readEntry(ZipInputStream input, int max)throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n, total = 0;
        while ((n = input.read(buffer)) != -1) {
            total += n;
            if (total>max)throw new Exception(
                    "XLSX package part exceeds the 50 MB processing limit.");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
    private static String attribute(String attrs, String name) {
        Matcher m = Pattern.compile("(?:^|\\s)"+Pattern.quote(name)+"=\"([^\"]*)\"").matcher(attrs);
        return m.find() ? m.group(1):"";
    }
    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
    private static String xmlDecode(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;",
                "\"").replace("&apos;", "'");
    }
}
