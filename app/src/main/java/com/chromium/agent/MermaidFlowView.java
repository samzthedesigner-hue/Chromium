package com.chromium.agent;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;
import java.util.*;
import java.util.regex.*;
/** Small native renderer for common Mermaid flowchart TD/TB/graph declarations. */
        public final class MermaidFlowView extends View {
    private static final class Node {
        String id, label, shape = "rect";
        int level;
        float x, y, w, h;
        Node(String id, String label, String shape) {
            this.id = id;
            this.label = label;
            this.shape = shape;
        }
    }
    private static final class Edge {
        String from, to, label;
        Edge(String f, String t, String l) {
            from = f;
            to = t;
            label = l;
        }
    }
    private final LinkedHashMap<String, Node> nodes = new LinkedHashMap<>();
    private final ArrayList<Edge> edges = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float nodeH, topGap, levelGap, sideGap;
    private int levels = 1;
    public MermaidFlowView(Context context, String source) {
        super(context);
        nodeH = dp(66);
        topGap = dp(28);
        levelGap = dp(76);
        sideGap = dp(18);
        parse(source == null ? "":source);
        layoutLevels();
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }
    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources()
                .getDisplayMetrics());
    }
    private void parse(String source) {
        Pattern definition = Pattern.compile((
                "([A-Za-z][A-Za-z0-9_]*)\\s*(\\[([^\\]]*)\\]|\\{([^}]*)\\}|\\" +
                "(\\(([^)]*)\\)\\))"));
        String[] lines = source.split("\\r?\\n");
        for (String raw:lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("%%") || line.matches(
                    "(?i)^(flowchart|graph)\\s+(TD|TB|BT|LR|RL)$"))continue;
            Matcher defs = definition.matcher(line);
            while (defs.find()) {
                String id = defs.group(1), label = defs.group(3) != null ? defs.group(3):defs.group(
                        4) != null ? defs.group(4):defs.group(5);
                String shape = defs.group(3) != null ? "rect":defs.group(4) != null ? "diamond":
                        "ellipse";
                nodes.putIfAbsent(id, new Node(id, label == null || label.isEmpty() ? id:label,
                        shape));
            }
            if (line.contains("-->")) {
                String[] pieces = line.split("-->");
                for (int i = 0; i<pieces.length-1; i++) {
                    String left = firstId(pieces[i]), rightPart = pieces[i+1].trim();
                    Matcher lm = Pattern.compile("^\\|([^|]+)\\|").matcher(rightPart);
                    String label = lm.find() ? lm.group(1):"";
                    String right = firstId(rightPart.replaceFirst("^\\|[^|]+\\|", ""));
                    if (left != null && right != null) {
                        nodes.putIfAbsent(left, new Node(left, left, "rect"));
                        nodes.putIfAbsent(right, new Node(right, right, "rect"));
                        edges.add(new Edge(left, right, label));
                    }
                }
            }
        }
    }
    private String firstId(String text) {
        Matcher m = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)").matcher(text.replaceAll(
                "^\\s*\\|[^|]+\\|", ""));
        return m.find() ? m.group(1):null;
    }
    private void layoutLevels() {
        if (nodes.isEmpty())return;
        HashMap<String, List<String>> next = new HashMap<>();
        for (Edge e:edges)next.computeIfAbsent(e.from, k -> new ArrayList<>()).add(e.to);
        String root = nodes.keySet().iterator().next();
        HashSet<String> seen = new HashSet<>();
        ArrayDeque<String> q = new ArrayDeque<>();
        nodes.get(root).level = 0;
        seen.add(root);
        q.add(root);
        while (!q.isEmpty()) {
            String id = q.remove();
            Node n = nodes.get(id);
            for (String child:next.getOrDefault(id, Collections.emptyList())) {
                if (seen.add(child)) {
                    nodes.get(child).level = n.level+1;
                    q.add(child);
                }
            }
        }
        levels = 1;
        for (Node n:nodes.values())levels = Math.max(levels, n.level+1);
    }
    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width == 0)width = (int)dp(320);
        int height = (int)(topGap*2+levels*(nodeH+levelGap));
        setMeasuredDimension(width, height);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (nodes.isEmpty()) {
            paint.setColor(0xffb8c0cc);
            paint.setTextSize(dp(14));
            canvas.drawText("No supported flowchart nodes found.", dp(12), dp(28), paint);
            return;
        }
        ArrayList<List<Node>> rows = new ArrayList<>();
        for (int i = 0; i<levels; i++)rows.add(new ArrayList<>());
        for (Node n:nodes.values())rows.get(Math.min(n.level, levels-1)).add(n);
        float width = getWidth();
        for (List<Node> row:rows) {
            if (row.isEmpty())continue;
            float gap = sideGap;
            float nw = Math.min(dp(160), (width-dp(28)-gap*(row.size()-1))/row.size());
            nw = Math.max(dp(82), nw);
            float total = nw*row.size()+gap*(row.size()-1);
            float x = (width-total)/2;
            for (Node n:row) {
                n.x = x;
                n.y = topGap+n.level*(nodeH+levelGap);
                n.w = nw;
                n.h = nodeH;
                x += nw+gap;
            }
        }
        paint.setStrokeWidth(dp(2));
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xff8ba6d9);
        for (Edge e:edges) {
            Node a = nodes.get(e.from), b = nodes.get(e.to);
            if (a == null || b == null)continue;
            float sx = a.x+a.w/2, sy = a.y+a.h, tx = b.x+b.w/2, ty = b.y;
            if (b.level <= a.level) {
                sy = a.y+a.h/2;
                ty = b.y+b.h/2;
                sx = a.x+a.w;
                tx = b.x;
            }
            canvas.drawLine(sx, sy, tx, ty, paint);
            drawArrow(canvas, sx, sy, tx, ty);
            if (!e.label.isEmpty()) {
                paint.setStyle(Paint.Style.FILL);
                paint.setTextSize(dp(11));
                paint.setColor(0xffd7e2f3);
                canvas.drawText(e.label, (sx+tx)/2+dp(4), (sy+ty)/2-dp(4), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xff8ba6d9);
            }
        }
        for (Node n:nodes.values())drawNode(canvas, n);
    }
    private void drawArrow(Canvas c, float sx, float sy, float tx, float ty) {
        float angle = (float)Math.atan2(ty-sy, tx-sx), len = dp(9);
        Path p = new Path();
        p.moveTo(tx, ty);
        p.lineTo(tx-len*(float)Math.cos(angle-Math.PI/6), ty-len*(float)Math.sin(angle-Math.PI/6));
        p.moveTo(tx, ty);
        p.lineTo(tx-len*(float)Math.cos(angle+Math.PI/6), ty-len*(float)Math.sin(angle+Math.PI/6));
        c.drawPath(p, paint);
    }
    private void drawNode(Canvas c, Node n) {
        RectF r = new RectF(n.x, n.y, n.x+n.w, n.y+n.h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff1b2432);
        if ("ellipse".equals(n.shape))c.drawOval(r, paint);
        else if ("diamond".equals(n.shape)) {
            Path p = new Path();
            p.moveTo(r.centerX(), r.top);
            p.lineTo(r.right, r.centerY());
            p.lineTo(r.centerX(), r.bottom);
            p.lineTo(r.left, r.centerY());
            p.close();
            c.drawPath(p, paint);
        }
        else c.drawRoundRect(r, dp(12), dp(12), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xff6d9be8);
        if ("ellipse".equals(n.shape))c.drawOval(r, paint);
        else if ("diamond".equals(n.shape)) {
            Path p = new Path();
            p.moveTo(r.centerX(), r.top);
            p.lineTo(r.right, r.centerY());
            p.lineTo(r.centerX(), r.bottom);
            p.lineTo(r.left, r.centerY());
            p.close();
            c.drawPath(p, paint);
        }
        else c.drawRoundRect(r, dp(12), dp(12), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xfff1f5fb);
        paint.setTextSize(dp(13));
        paint.setTextAlign(Paint.Align.CENTER);
        String label = n.label == null ? n.id:n.label;
        String[] words = label.split("\\s+");
        ArrayList<String> lines = new ArrayList<>();
        String line = "";
        for (String word:words) {
            String candidate = line.isEmpty() ? word:line+" "+word;
            if (paint.measureText(candidate)>n.w-dp(16) && !line.isEmpty()) {
                lines.add(line);
                line = word;
            } else line = candidate;
        }
        if (!line.isEmpty())lines.add(line);
        if (lines.size()>3)lines = new ArrayList<>(lines.subList(0, 3));
        float y = r.centerY()-(lines.size()-1)*dp(8)+dp(4);
        for (String s:lines) {
            if (paint.measureText(s)>n.w-dp(12))s = s.substring(0, Math.max(1, Math.min(s.length(),
                    (int)(s.length()*(n.w-dp(12))/paint.measureText(s)))));
            c.drawText(s, r.centerX(), y, paint);
            y += dp(16);
        }
    }
}
