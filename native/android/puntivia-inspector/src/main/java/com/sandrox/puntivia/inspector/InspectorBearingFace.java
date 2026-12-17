package com.sandrox.puntivia.inspector;

import android.graphics.*;

/** Cache the static plates at display density. Neither the plates nor the pulse sample the map. */
final class InspectorBearingFace {
    static final int HALF = 86;
    static final float INNER = 59.5f;
    private static final float OUTER = 76;
    private final boolean dark;
    private final int size;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Path annulus = new Path();

    InspectorBearingFace(InspectorViews ui) {
        dark = ui.dark;
        size = 2 * ui.dp(HALF);
        annulus.setFillType(Path.FillType.EVEN_ODD);
        annulus.addCircle(0, 0, OUTER, Path.Direction.CW);
        annulus.addCircle(0, 0, INNER, Path.Direction.CW);
    }

    private Bitmap plate(java.util.function.Consumer<Canvas> draw) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.translate(size / 2f, size / 2f);
        canvas.scale(size / (2f * HALF), size / (2f * HALF));
        draw.accept(canvas);
        pen.setShader(null);
        return bitmap;
    }
    private static int ink(int rgb, float alpha) { return rgb | Math.round(255 * alpha) << 24; }

    private void glow(Canvas c, float x, float y, float radius, int[] colors, float[] stops) {
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(Color.WHITE);
        pen.setShader(new RadialGradient(x,y,radius,colors,stops,Shader.TileMode.CLAMP));
        c.drawCircle(x,y,radius,pen);
        pen.setShader(null);
    }
    private void arc(Canvas c, float r, float from, float to, float width, int color) {
        pen.setColor(color);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(width);
        c.drawArc(-r,-r,r,r,from-90,to-from,false,pen);
    }
    Bitmap frame() {
        return plate(c -> {
            int shadow = dark ? 0x080E19 : 0x28434B;
            glow(c,0,1.8f,83,new int[]{shadow,ink(shadow,.14f),shadow},new float[]{.76f,.90f,1});
            c.save();
            c.clipPath(annulus);
            int[] material = dark
                    ? new int[]{ink(0x466077,.65f),ink(0x192B3C,.66f),ink(0x292432,.57f),ink(0x765747,.50f)}
                    : new int[]{ink(0xE5F7F8,.82f),ink(0xD1E3E4,.68f),ink(0xF3F4E9,.66f),ink(0xE0D8C5,.74f)};
            pen.setShader(new LinearGradient(-31,-70,31,70,material,new float[]{0,.32f,.74f,1},Shader.TileMode.CLAMP));
            c.drawPath(annulus,pen);
            glow(c,0,0,OUTER,new int[]{0x3DFFFFFF,0xFFFFFF,0xFFFFFF,0x3DFFFFFF},new float[]{.78f,.81f,.97f,1});
            c.restore();
            arc(c,OUTER+.4f,0,360,.9f,ink(shadow,dark ? .72f : .40f));
            arc(c,OUTER-.5f,0,360,.8f,ink(dark ? 0xF9DABB : 0xFFFFFF,dark ? .44f : .92f));
            arc(c,INNER,0,360,.8f,ink(dark ? 0xFFDBB8 : 0x516969,dark ? .42f : .55f));
            arc(c,INNER+1,0,360,.75f,ink(0xFFFFFF,dark ? .10f : .88f));
            arc(c,OUTER-.5f,289,332,.95f,ink(0xFFFFFF,.70f));
            int hue = dark ? 0xFFAA63 : 0xE87D30;
            glow(c,0,0,INNER,new int[]{ink(hue,.04f),ink(hue,dark ? .36f : .13f),ink(hue,.08f),hue},new float[]{0,.17f,.49f,1});
        });
    }
    Bitmap scale() {
        return plate(c -> {
            c.save();
            c.clipPath(annulus);
            glow(c,0,-OUTER,36,new int[]{0x5C6CC8FA,0x006CC8FA},new float[]{0,1});
            glow(c,0,OUTER,36,new int[]{0x38FFAA60,0x00FFAA60},new float[]{0,1});
            c.restore();
            pen.setStrokeCap(Paint.Cap.ROUND);
            // The two pole marks stay diametrically opposite as the map turns.
            float halfArc = 27;
            arc(c,OUTER-.2f,-halfArc,halfArc,1.45f,ink(dark ? 0xA0DFFF : 0x216481,.98f));
            arc(c,OUTER-.2f,180-halfArc,180+halfArc,1.45f,ink(dark ? 0xFFBF87 : 0xB96A34,.86f));
            for (int k=1;k<36;k++) {
                c.rotate(10);
                boolean cardinal = k%9==0, major = k%3==0;
                float end = cardinal ? 72.5f : major ? 70.5f : 67;
                pen.setStrokeWidth(cardinal ? 1.65f : major ? 1.25f : .86f);
                pen.setColor(ink(dark ? 0xF7F4E9 : 0x193E47,cardinal ? .98f : major ? .85f : .57f));
                c.drawLine(0,-63,0,-end,pen);
            }
        });
    }
    Bitmap beam() {
        return plate(c -> {
            int warm = dark ? 0xFFAD67 : 0xDB681A;
            c.save();
            Path sector = new Path();
            sector.moveTo(0,0);
            sector.arcTo(-INNER,-INNER,INNER,INNER,-112.5f,45,false);
            sector.close();
            c.clipPath(sector);
            glow(c,0,0,INNER,new int[]{warm,ink(warm,dark ? .61f : .46f),ink(warm,dark ? .34f : .23f)},new float[]{.14f,.36f,1});
            c.restore();
            glow(c,0,-66,20,new int[]{ink(warm,.63f),ink(warm,.20f),warm},new float[]{0,.46f,1});
            arc(c,INNER,-22.5f,22.5f,1.15f,ink(dark ? 0xFFCB92 : 0xB95618,.85f));
            Path arrow = new Path();
            arrow.moveTo(0,-82); arrow.lineTo(5.5f,-72); arrow.lineTo(-5.5f,-72); arrow.close();
            pen.setStyle(Paint.Style.FILL);
            pen.setColor(dark ? 0xFFFFD399 : 0xFFC95519);
            c.drawPath(arrow,pen);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setStrokeWidth(1);
            pen.setColor(ink(dark ? 0x683416 : 0xFFF9E4,.98f));
            c.drawPath(arrow,pen);
        });
    }
    // Paint once per arrival frame, with fixed stroke widths independent of the radius.
    static final class Pulse extends android.view.View {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int glow, core;
        private float radius, gain;

        Pulse(InspectorViews ui) {
            super(ui.context);
            stroke.setStyle(Paint.Style.STROKE);
            glow = ui.dark ? 0xFFAF62 : 0xEB7620;
            core = ui.dark ? 0xFFE1AF : 0xC1591C;
        }

        void update(float radius, float gain) {
            this.radius = radius;
            this.gain = gain;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (gain <= 0) return;
            float unit = getWidth() / (2f * HALF);
            canvas.translate(getWidth()/2f, getHeight()/2f);
            canvas.scale(unit, unit);
            ring(canvas, 5, glow, .075f);
            ring(canvas, 3.2f, glow, .14f);
            ring(canvas, 1.95f, glow, .26f);
            ring(canvas, 1, core, .92f);
        }

        private void ring(Canvas canvas, float width, int color, float opacity) {
            stroke.setColor(ink(color, opacity * gain));
            stroke.setStrokeWidth(width);
            canvas.drawCircle(0, 0, radius, stroke);
        }
    }
}
