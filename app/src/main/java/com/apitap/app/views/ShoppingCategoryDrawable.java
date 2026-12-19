package com.apitap.app.views;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.Xml;

import androidx.core.graphics.PathParser;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Draws David's category SVG pack, including SVGs downloaded for new category IDs. */
final class ShoppingCategoryDrawable extends Drawable {
    private static final class Shape {
        final Path path;
        final float x, y, width, height, radius;
        final int kind; // 0 path, 1 circle, 2 rounded rectangle

        Shape(Path path) { this.path = path; x = y = width = height = radius = 0; kind = 0; }
        Shape(int kind, float x, float y, float width, float height, float radius) {
            this.kind = kind; this.x = x; this.y = y;
            this.width = width; this.height = height; this.radius = radius; path = null;
        }
    }

    private final int background;
    private final List<Shape> glyph;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha = 255;
    private ColorFilter colorFilter;

    private ShoppingCategoryDrawable(int background, List<Shape> glyph) {
        this.background = background;
        this.glyph = glyph;
    }

    static ShoppingCategoryDrawable placeholder(int background) {
        return new ShoppingCategoryDrawable(background, new ArrayList<>());
    }

    static ShoppingCategoryDrawable fromSvg(InputStream input, int background)
            throws IOException, XmlPullParserException {
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(input, "UTF-8");
        List<Shape> shapes = new ArrayList<>();
        int svgBackground = background;
        boolean inGlyph = false;
        int event;
        while ((event = parser.next()) != XmlPullParser.END_DOCUMENT) {
            String tag = parser.getName();
            if (event == XmlPullParser.START_TAG && "g".equals(tag)) {
                inGlyph = true;
            } else if (event == XmlPullParser.END_TAG && "g".equals(tag)) {
                inGlyph = false;
            } else if (event == XmlPullParser.START_TAG && !inGlyph && "rect".equals(tag)) {
                String fill = parser.getAttributeValue(null, "fill");
                if (fill != null && fill.startsWith("#")) svgBackground = Color.parseColor(fill);
            } else if (event == XmlPullParser.START_TAG && inGlyph) {
                if ("path".equals(tag)) {
                    Path path = PathParser.createPathFromPathData(parser.getAttributeValue(null, "d"));
                    if (path != null) shapes.add(new Shape(path));
                } else if ("circle".equals(tag)) {
                    shapes.add(new Shape(1, number(parser, "cx"), number(parser, "cy"),
                            0, 0, number(parser, "r")));
                } else if ("rect".equals(tag)) {
                    shapes.add(new Shape(2, number(parser, "x"), number(parser, "y"),
                            number(parser, "width"), number(parser, "height"), number(parser, "rx")));
                }
            }
        }
        if (shapes.isEmpty()) throw new IOException("SVG has no icon drawing");
        return new ShoppingCategoryDrawable(svgBackground, shapes);
    }

    private static float number(XmlPullParser parser, String attribute) {
        String value = parser.getAttributeValue(null, attribute);
        return value == null ? 0 : Float.parseFloat(value);
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        int saved = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(bounds.width() / 116f, bounds.height() / 116f);

        paint.reset();
        paint.setAntiAlias(true);
        paint.setColorFilter(colorFilter);
        paint.setColor(background);
        paint.setAlpha(alpha);
        canvas.drawRoundRect(0, 0, 116, 116, 30, 30, paint);
        paint.setShader(new LinearGradient(0, 0, 70, 116,
                new int[]{0x33FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(0, 0, 116, 116, 30, 30, paint);
        paint.setShader(null);

        canvas.translate(28, 28);
        canvas.scale(2.5f, 2.5f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.9f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(Color.WHITE);
        paint.setAlpha(alpha);
        for (Shape shape : glyph) {
            if (shape.kind == 0) canvas.drawPath(shape.path, paint);
            else if (shape.kind == 1) canvas.drawCircle(shape.x, shape.y, shape.radius, paint);
            else canvas.drawRoundRect(shape.x, shape.y, shape.x + shape.width,
                    shape.y + shape.height, shape.radius, shape.radius, paint);
        }
        canvas.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) { this.alpha = alpha; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { colorFilter = filter; invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
