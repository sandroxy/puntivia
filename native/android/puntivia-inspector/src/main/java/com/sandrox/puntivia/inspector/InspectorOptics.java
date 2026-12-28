package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

/** The light belongs to the page or material, independently of the user's action colour. */
final class InspectorOptics {
    enum Material { CANVAS, FACE, BOOKMARK }
    enum Mark { GAUGE, GRID, PIN, PATH, TRACK, SHAPES, GLOBE, BLOCKS, RADIUS, POINT, LINE, POLYGON, CIRCLE }
    /** A one-pixel divider does not change the layout or the touchable width. */
    static Drawable rule(int color, int thickness) {
        return new Drawable() {
            final Paint paint = new Paint();
            { paint.setColor(color); }
            @Override public void draw(Canvas canvas) {
                Rect r = getBounds();
                canvas.drawRect(r.left, r.bottom - thickness, r.right, r.bottom, paint);
            }
            @Override public void setAlpha(int value) { paint.setAlpha(value); invalidateSelf(); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
    static int etch(InspectorViews u) { return u.dark ? 0xffd6b58e : 0xff795735; }
    static TextView title(InspectorViews u, String text, int size) {
        TextView result = u.text(size,u.ink,false);
        result.setTypeface(chinese(u) ? u.displaySerif : u.serif);
        result.setText(text);
        result.setLetterSpacing(.015f);
        return result;
    }
    static boolean chinese(InspectorViews u) {
        return "zh".equals(u.context.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    static int canvasBottom(boolean dark) { return dark ? 0xff0c171b : 0xffd7e4e6; }

    static Drawable material(InspectorViews u, Material type, int radius) {
        return material(u, type, radius, null);
    }
    static Drawable material(InspectorViews u, Material type, int radius, InspectorExchange motion) {
        return new Drawable() {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF rect = new RectF();
            final float corner = u.dp(radius);
            Shader base,light,edge;
            @Override protected void onBoundsChange(Rect b) {
                rect.set(b);
                if (b.isEmpty()) return;
                float w = b.width(), h = b.height();
                boolean dark = u.dark, canvas = type == Material.CANVAS;
                int[] colors;
                if (canvas) colors = dark ? new int[]{0xff142225,0xff111e22,canvasBottom(true)}
                                         : new int[]{0xfff6f3e7,0xffe6ebe6,canvasBottom(false)};
                else if (type == Material.FACE) colors = dark ? new int[]{0xff2b4039,0xff233a34,0xff2d3d33}
                                         : new int[]{0xffe6f0e6,0xffd3e3da,0xffd2dfd3};
                else colors = dark ? new int[]{0xff203035,0xff152326,0xff101d20}
                                   : new int[]{0xfff9f9ef,0xffedf3ee,0xffe2ece7};
                base = new LinearGradient(0,0,canvas ? 0 : w*.52f,h,colors,null,Shader.TileMode.CLAMP);
                int tint = dark ? 0x20e5d2a7 : 0x80ffffff;
                light = new RadialGradient(canvas ? 0 : w*.94f,0,canvas ? w*.74f : w*.65f,
                        canvas ? (dark ? 0x1ab6b79f : 0x7ffff9dd) : tint, tint & 0x00ffffff,Shader.TileMode.CLAMP);
                edge = new LinearGradient(0,0,w*.23f,h,new int[]{dark ? 0x8be5d2a7 : 0xcfffffff,
                    dark ? 0x465f7773 : 0x557c9189,u.outline},null,Shader.TileMode.CLAMP);
            }
            @Override public void draw(Canvas c) {
                if (rect.isEmpty()) return;
                if (motion != null && motion.active()) {
                    motion.draw(c, rect, corner, base, light, edge);
                    return;
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(base);
                c.drawRoundRect(rect,corner,corner,paint);
                paint.setShader(light);
                c.drawRoundRect(rect,corner,corner,paint);
                if (type == Material.CANVAS) return;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1,u.dp(1)*.8f));
                paint.setShader(edge);
                float inset = paint.getStrokeWidth()/2;
                rect.inset(inset,inset);
                c.drawRoundRect(rect,corner,corner,paint);
                rect.inset(-inset,-inset);
            }
            @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(),corner); }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    static View mark(InspectorViews u,Mark kind) {
        View mark = new View(u.context) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path = new Path();
            void line(Canvas c,float x,float y,float a,float b) { c.drawLine(x,y,a,b,p); }
            void dot(Canvas c,float x,float y,float r) {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.STROKE);
            }
            private void building(Canvas c, int x, int y, int half, int height) {
                c.save();
                c.translate(x,y);
                path.rewind();
                path.moveTo(-half,-height); path.lineTo(0,-height-half*.5f);
                path.lineTo(half,-height); path.lineTo(half,0);
                path.lineTo(0,half*.5f); path.lineTo(-half,0); path.close();
                c.drawPath(path,p);
                line(c,-half,-height,0,-height+half*.5f);
                line(c,0,-height+half*.5f,half,-height);
                line(c,0,-height+half*.5f,0,half*.5f);
                c.restore();
            }
            @Override protected void onDraw(Canvas c) {
                float scale = getResources().getDisplayMetrics().density;
                c.scale(scale,scale);
                float w = getWidth()/scale,h = getHeight()/scale,y=h/2;
                p.setColor(etch(u)); p.setStrokeWidth(.78f); p.setStyle(Paint.Style.STROKE);
                path.rewind();
                switch (kind) {
                    case GAUGE:
                    case GLOBE:
                        boolean globe = kind == Mark.GLOBE;
                        float r = globe ? w*.385f : w*.4f;
                        c.translate(w/2,globe ? y : h*.78f);
                        if (globe) c.rotate(-26);
                        p.setAlpha(globe ? 200 : 130);
                        c.drawArc(-r,-r,r,r,180,globe ? 360 : 180,false,p);
                        c.save();
                        for (int i=0; i<(globe ? 72 : 25); i++) {
                            line(c,-r-4,0,-r+(i%6==0 ? 5 : -2),0);
                            c.rotate(globe ? 5 : 7.5f);
                        }
                        c.restore();
                        if (globe) {
                            c.drawOval(-r*.45f,-r,r*.45f,r,p);
                            c.drawOval(-r,-r*.42f,r,r*.42f,p);
                            line(c,0,-r-7,0,r+7); line(c,-r-7,0,r+7,0);
                            dot(c,r*.48f,0,3);
                        } else {
                            c.drawArc(-r*.55f,-r*.55f,r*.55f,r*.55f,180,180,false,p);
                            line(c,0,0,r*.48f,-r*.65f);
                            p.setAlpha(255); dot(c,0,0,2.4f);
                        }
                        break;
                    case RADIUS:
                        c.translate(w/2, y);
                        c.scale(w/96, w/96);
                        p.setAlpha(95);
                        c.drawCircle(0,0,12,p);
                        c.drawCircle(0,0,24,p);
                        p.setAlpha(180);
                        c.drawCircle(0,0,36,p);
                        c.save();
                        for (int i = 0; i < 36; i++) {
                            line(c,38,0,i%9 == 0 ? 43 : 40,0);
                            c.rotate(10);
                        }
                        c.restore();
                        p.setAlpha(255);
                        c.rotate(-30);
                        line(c,0,0,36,0);
                        dot(c,0,0,2.5f);
                        dot(c,36,0,2);
                        break;
                    case BLOCKS:
                        // A small axonometric street corner, independent of actual location or map data.
                        c.translate(w/2, y + w*.09f);
                        c.scale(w/100, w/100);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        p.setAlpha(115);
                        path.moveTo(0,-23); path.lineTo(48,1); path.lineTo(0,25); path.lineTo(-48,1); path.close();
                        c.drawPath(path,p);
                        line(c,-48,5,0,29); line(c,0,29,48,5);
                        line(c,-24,-11,24,13); line(c,-24,13,24,-11);
                        p.setAlpha(210);
                        building(c,-22,0,14,13);
                        building(c,0,11,14,8);
                        building(c,22,0,14,19);
                        p.setAlpha(255);
                        line(c,0,-32,0,-13); dot(c,0,-32,3.5f);
                        p.setAlpha(120);
                        c.drawCircle(0,-32,7,p);
                        break;
                    case GRID:
                        p.setAlpha(150);
                        for (int i=0;i<8;i++) line(c,7+i*7,y-5,5+i*7,y-1);
                        line(c,0,h-3,w-6,h-3); break;
                    case PIN:
                    case PATH:
                        float end=w-10;
                        dot(c,6,y+2,2);
                        if (kind==Mark.PIN) {
                            line(c,6,y+2,end-4,y+2); c.drawCircle(end,y+2,4,p);
                            line(c,end,y-5,end,y-1); line(c,end,y+5,end,y+9);
                            line(c,end+3,y+2,end+7,y+2);
                        } else {
                            path.moveTo(6,y+2);path.lineTo(w*.34f,y+2);path.lineTo(w*.435f,y-4);path.lineTo(end-3,y-4);
                            c.drawPath(path,p); c.drawCircle(end,y-4,3,p);
                        }
                        break;
                    case TRACK:
                        dot(c,5,y+8,2);
                        line(c,5,y+8,w*.32f,y+8); line(c,w*.32f,y+8,w*.51f,y-6);
                        line(c,w*.51f,y-6,w-10,y-6);
                        c.drawCircle(w-8,y-6,5,p); dot(c,w-8,y-6,1.8f);
                        for(int i=0;i<8;i++) {
                            float x=w*.53f+i*4;
                            line(c,x,y+9,x,y+(i%3==0?2:6));
                        }
                        break;
                    case POINT:
                        dot(c, w/2, y, 2.5f);
                        c.drawCircle(w/2, y, 7, p);
                        break;
                    case LINE:
                        line(c, 2, y+5, 10, y-6);
                        line(c, 10, y-6, 21, y);
                        dot(c, 2, y+5, 1.6f);
                        dot(c, 10, y-6, 1.6f);
                        dot(c, 21, y, 1.6f);
                        break;
                    case POLYGON:
                        path.moveTo(3, y-8); path.lineTo(18, y-5);
                        path.lineTo(21, y+7); path.lineTo(6, y+9);
                        path.close();
                        c.drawPath(path, p);
                        dot(c, 3, y-8, 1.6f); dot(c, 21, y+7, 1.6f);
                        break;
                    case CIRCLE:
                        c.drawCircle(w/2, y, 9, p);
                        dot(c, w/2, y, 1.5f);
                        line(c, w/2, y, w/2+9, y);
                        break;
                    case SHAPES:
                        c.scale(Math.min(1,w/165),1);
                        dot(c,9,y,2);line(c,30,y+3,45,y-10);line(c,45,y-10,61,y);
                        path.moveTo(80,y-10);path.lineTo(101,y-6);path.lineTo(107,y+11);
                        path.lineTo(80,y+7);path.close();c.drawPath(path,p);
                        c.drawCircle(136,y,11,p);line(c,121,y,151,y);line(c,136,y-15,136,y+15);break;
                }
            }
        };
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return mark;
    }
}
