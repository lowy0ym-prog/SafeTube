package free.rm.skytube.businessobjects.whitelist;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.widget.ImageView;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Channel (and commenter) pictures. SafeTube never downloads a profile picture: the four default channels
 * ship their official picture inside the app (assets/avatars/CHANNELID.jpg) and every other channel gets a
 * round letter picture. So nothing is requested from googleusercontent.com / ggpht.com, which also cannot
 * show a person that was not reviewed.
 */
public final class ChannelAvatars {
    private static final Map<String, Bitmap> CACHE = new HashMap<>();

    private ChannelAvatars() { }

    /** Sets the picture of a channel: the bundled official one if there is one, else a letter circle. */
    public static void apply(ImageView view, String channelRef, String title) {
        Drawable d = null;
        String id = Whitelist.normalizeChannelId(channelRef);
        if (id != null) d = bundled(view.getContext(), id);
        Log.i("SAFETUBE_AVATAR", (d != null ? "bundled" : "letter") + " | " + title);
        view.setImageDrawable(d != null ? d : new Letter(title));
    }

    /** Commenters and anyone else: always the letter circle, never a downloaded picture. */
    public static void letter(ImageView view, String name) {
        view.setImageDrawable(new Letter(name));
    }

    private static Drawable bundled(Context c, String id) {
        Bitmap bmp;
        synchronized (CACHE) {
            if (CACHE.containsKey(id)) bmp = CACHE.get(id);
            else {
                bmp = null;
                try (InputStream in = c.getAssets().open("avatars/" + id + ".jpg")) {
                    bmp = BitmapFactory.decodeStream(in);
                } catch (Exception ignored) { }
                CACHE.put(id, bmp);
            }
        }
        if (bmp == null) return null;
        RoundedBitmapDrawable r = RoundedBitmapDrawableFactory.create(c.getResources(), bmp);
        r.setCircular(true);
        return r;
    }

    /** Round coloured circle with the first letter. */
    public static final class Letter extends Drawable {
        private static final int[] COLORS = {0xFF1E6F8C, 0xFF7A4EAB, 0xFF2E8B57, 0xFFB5651D, 0xFFA23B5B, 0xFF4B6584};
        private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String letter;

        public Letter(String title) {
            String t = title == null ? "" : title.trim();
            letter = t.isEmpty() ? "?" : t.substring(0, t.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
            circle.setColor(COLORS[Math.abs(t.hashCode()) % COLORS.length]);
            text.setColor(0xFFFFFFFF);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            float rad = Math.min(r.width(), r.height()) / 2f;
            c.drawCircle(r.exactCenterX(), r.exactCenterY(), rad, circle);
            text.setTextSize(rad * 1.1f);
            c.drawText(letter, r.exactCenterX(), r.exactCenterY() - (text.descent() + text.ascent()) / 2f, text);
        }

        @Override public void setAlpha(int a) { circle.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { circle.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
