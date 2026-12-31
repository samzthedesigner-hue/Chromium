package com.chromium.agent;
import android.content.Context;
import android.view.View;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.*;
/** Lightweight native bar chart renderer. Input lines: label,value (or label:value). */
        public class MiniChartView extends View {
    private final ArrayList<String> labels = new ArrayList<>();
    private final ArrayList<Float> values = new ArrayList<>();
    private final Paint p = new Paint(3);
    public MiniChartView(Context c, String source) {
        super(c);
        for (String line:source.split("\\n")) {
            String[] a = line.contains(",") ? line.split(",", 2):line.split(":", 2);
            if (a.length == 2)try {
                labels.add(a[0].trim());
                values.add(Float.parseFloat(a[1].trim()));
            } catch (Exception ignored) {
            }
        }
        setMinimumHeight(220);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (values.isEmpty())return;
        float left = 56, top = 18, bottom = getHeight()-42, right = getWidth()-16;
        float max = 1;
        for (float v:values)max = Math.max(max, v);
        p.setColor(0xff8994aa);
        p.setStrokeWidth(2);
        c.drawLine(left, top, left, bottom, p);
        c.drawLine(left, bottom, right, bottom, p);
        float slot = (right-left)/values.size();
        for (int i = 0; i<values.size(); i++) {
            float h = (bottom-top)*Math.max(0, values.get(i))/max;
            RectF bar = new RectF(left+i*slot+slot*.15f, bottom-h, left+i*slot+slot*.85f, bottom);
            p.setColor(0xff6688ee);
            c.drawRoundRect(bar, 6, 6, p);
            p.setColor(0xffe6eaf2);
            p.setTextSize(24);
            String v = String.valueOf(values.get(i));
            c.drawText(v, bar.left, bottom-h-6, p);
            p.setTextSize(18);
            String label = labels.get(i);
            if (label.length()>10)label = label.substring(0, 10);
            c.drawText(label, left+i*slot, bottom+25, p);
        }
    }
}
