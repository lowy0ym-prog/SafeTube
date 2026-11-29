package free.rm.skytube.businessobjects.whitelist;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Plain tile shown instead of a playlist cover that is not allowed to load. */
public final class CoverHiddenDrawable extends Drawable {
    private final Paint bg = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CoverHiddenDrawable() {
        bg.setColor(0xFF37474F);
        text.setColor(0xFFCFD8DC);
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override public void draw(Canvas c) {
        Rect r = getBounds();
        c.drawRect(r, bg);
        text.setTextSize(Math.max(12f, r.height() / 9f));
        c.drawText("Cover hidden", r.exactCenterX(), r.exactCenterY() - (text.descent() + text.ascent()) / 2f, text);
    }

    @Override public void setAlpha(int a) { bg.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { bg.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
