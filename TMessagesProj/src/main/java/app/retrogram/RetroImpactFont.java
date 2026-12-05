package app.retrogram;

import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.os.Build;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The "Impact" choice of the photo / story editor's text tool.
 *
 * Impact itself is a Microsoft font that may not be redistributed, so the bundled look-alike is used:
 * {@code fonts/impact.ttf} is Anton (SIL OFL 1.1) for Latin, and {@code fonts/impact_cyr.ttf} is Oswald at weight 700
 * (SIL OFL 1.1), cut down to the Cyrillic blocks, as the first fallback, because Anton has no Cyrillic glyphs.
 * Everything else (emoji, CJK, ...) falls back to the system sans-serif.
 *
 * Loaded straight from the assets, not through {@code AndroidUtilities.getTypeface}, so the user's custom app font
 * ({@link RetroFont}) never replaces it.
 */
public final class RetroImpactFont {

    static final String LATIN = "fonts/impact.ttf";
    static final String CYRILLIC = "fonts/impact_cyr.ttf";

    private RetroImpactFont() {
    }

    public static Typeface create() {
        AssetManager assets = ApplicationLoader.applicationContext.getAssets();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Font latin = new Font.Builder(read(assets, LATIN)).build();
                Font cyrillic = new Font.Builder(read(assets, CYRILLIC)).build();
                return new Typeface.CustomFallbackBuilder(new FontFamily.Builder(latin).build())
                        .addCustomFallback(new FontFamily.Builder(cyrillic).build())
                        .setSystemFallback("sans-serif")
                        .build();
            } catch (Exception e) {
                FileLog.e("Retrogram: could not build the Impact font with its Cyrillic fallback", e);
            }
        }
        try {
            return Typeface.createFromAsset(assets, LATIN);
        } catch (Exception e) {
            FileLog.e("Retrogram: could not load the Impact font", e);
            return Typeface.create("sans-serif-condensed", Typeface.BOLD);
        }
    }

    /** {@link Font.Builder} wants a direct buffer; reading it ourselves also works for compressed assets. */
    private static ByteBuffer read(AssetManager assets, String path) throws IOException {
        try (InputStream in = assets.open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
            byte[] chunk = new byte[16 * 1024];
            int n;
            while ((n = in.read(chunk)) > 0) {
                out.write(chunk, 0, n);
            }
            byte[] bytes = out.toByteArray();
            ByteBuffer buffer = ByteBuffer.allocateDirect(bytes.length).order(ByteOrder.nativeOrder());
            buffer.put(bytes);
            buffer.rewind();
            return buffer;
        }
    }
}
