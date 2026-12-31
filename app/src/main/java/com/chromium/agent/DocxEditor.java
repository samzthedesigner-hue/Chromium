package com.chromium.agent;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
/** Safe OOXML text replacement across Word runs while preserving every other DOCX package part. */
        public final class DocxEditor {
    private static final String WORD_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String XML_NS = "http://www.w3.org/XML/1998/namespace";
    private DocxEditor() {
    }
    /** Writes a new DOCX and returns the number of replacements. */
            public static int replaceText(File source, File output, String find, String replacement)
            throws Exception {
        if (source == null || !source.isFile() || !source.getName().toLowerCase(java.util.Locale.US)
                .endsWith(".docx"))
                throw new Exception("A DOCX source file is required.");
        if (find == null || find.isEmpty() || find.length()>10000 || replacement == null ||
                replacement.length()>10000)
                throw new Exception(("Find and replacement text must be within the 1\u201310,000 c"
                + "haracter limits."));
        if (source.length()>100000000L)throw new Exception(
                "DOCX source exceeds the 100 MB processing limit.");
        int total = 0, entryCount = 0;
        long expanded = 0;
        boolean documentSeen = false;
        try(ZipInputStream input = new ZipInputStream(new FileInputStream(source));
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(output))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (++entryCount>10000)throw new Exception("DOCX package contains too many entries.");
                byte[] bytes = readEntry(input, isWordTextPart(entry.getName()) ?
                        12_000_000:50_000_000);
                expanded += bytes.length;
                if (expanded>150_000_000L)throw new Exception(
                        "Expanded DOCX package exceeds the 150 MB processing limit.");
                if ("word/document.xml".equals(entry.getName()))documentSeen = true;
                if (isWordTextPart(entry.getName())) {
                    int[] changed = {
                        0
                    };
                    bytes = replaceXml(bytes, find, replacement, changed);
                    total += changed[0];
                }
                ZipEntry copy = new ZipEntry(entry.getName());
                if (entry.getTime() >= 0)copy.setTime(entry.getTime());
                zip.putNextEntry(copy);
                zip.write(bytes);
                zip.closeEntry();
                input.closeEntry();
            }
        } catch (Exception e) {
            output.delete();
            throw e;
        }
        if (!documentSeen) {
            output.delete();
            throw new Exception("DOCX package has no word/document.xml part.");
        }
        return total;
    }
    private static boolean isWordTextPart(String name) {
        return name.matches(("word/(document|header[0-9]*|footer[0-9]*|footnotes|endnotes|" +
                "comments)\\.xml"));
    }
    private static byte[] readEntry(ZipInputStream input, int max)throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n, total = 0;
        while ((n = input.read(buffer)) != -1) {
            total += n;
            if (total>max)throw new Exception(
                    "A DOCX package part exceeds its processing size limit.");
            output.write(buffer, 0, n);
        }
        return output.toByteArray();
    }
    private static byte[] replaceXml(byte[] source, String find, String replacement, int[] count)
            throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setExpandEntityReferences(false);
        try {
            factory.setXIncludeAware(false);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Exception ignored) {
        }
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(source));
        NodeList paragraphs = document.getElementsByTagNameNS(WORD_NS, "p");
        for (int p = 0; p<paragraphs.getLength(); p++) {
            List<Element> nodes = new ArrayList<>();
            collectTextNodes(paragraphs.item(p), nodes);
            int cursor = 0;
            while (true) {
                StringBuilder joined = new StringBuilder();
                for (Element node:nodes)joined.append(node.getTextContent());
                int at = joined.indexOf(find, cursor);
                if (at<0)break;
                int end = at+find.length(), offset = 0, startIndex = -1, endIndex = -1, startOffset
                        = 0, endOffset = 0;
                for (int i = 0; i<nodes.size(); i++) {
                    int length = nodes.get(i).getTextContent().length();
                    if (startIndex<0 && at<offset+length) {
                        startIndex = i;
                        startOffset = at-offset;
                    }
                    if (endIndex<0 && end <= offset+length) {
                        endIndex = i;
                        endOffset = end-offset;
                        break;
                    }
                    offset += length;
                }
                if (startIndex<0 || endIndex<0)break;
                String startText = nodes.get(startIndex).getTextContent();
                if (startIndex == endIndex) {
                    setText(nodes.get(startIndex), startText.substring(0, startOffset)+replacement+
                            startText.substring(endOffset));
                } else {
                    setText(nodes.get(startIndex), startText.substring(0, startOffset)+replacement);
                    for (int i = startIndex+1; i<endIndex; i++)setText(nodes.get(i), "");
                    String endText = nodes.get(endIndex).getTextContent();
                    setText(nodes.get(endIndex), endText.substring(endOffset));
                }
                count[0]++;
                if (count[0]>10000)throw new Exception(
                        "DOCX replacement exceeds 10,000 occurrences.");
                cursor = at+replacement.length();
            }
        }
        TransformerFactory transformerFactory = TransformerFactory.newInstance();
        try {
            transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (Exception ignored) {
        }
        Transformer transformer = transformerFactory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        transformer.transform(new DOMSource(document), new StreamResult(output));
        return output.toByteArray();
    }
    private static void collectTextNodes(Node parent, List<Element> out) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i<children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE)continue;
            if (WORD_NS.equals(child.getNamespaceURI()) && "p".equals(child.getLocalName()))continue;
            if (WORD_NS.equals(child.getNamespaceURI()) && "t".equals(child.getLocalName()))out.add(
                    (Element)child);
            else collectTextNodes(child, out);
        }
    }
    private static void setText(Element node, String value) {
        node.setTextContent(value);
        if (!value.isEmpty() && (Character.isWhitespace(value.charAt(0)) || Character.isWhitespace(
                value.charAt(value.length()-1))))
                node.setAttributeNS(XML_NS, "xml:space", "preserve");
    }
}
