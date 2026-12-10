package app.retrogram.shot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class QuoteColorTest {

    @Test
    public void solidColours() {
        assertEquals(Integer.valueOf(0xFFCBAFFF), QuoteColor.parseOne("cbafff"));
        assertEquals(Integer.valueOf(0xFFCBAFFF), QuoteColor.parseOne("#CBAFFF"));
        assertEquals(Integer.valueOf(0xFFAABBCC), QuoteColor.parseOne("#abc"));
        assertEquals(Integer.valueOf(0x80112233), QuoteColor.parseOne("#11223380"));
        assertEquals(Integer.valueOf(0xFF87CEEB), QuoteColor.parseOne("SkyBlue"));
        assertEquals(Integer.valueOf(0xFF010203), QuoteColor.parseOne("rgb(1, 2, 3)"));
        assertEquals(Integer.valueOf(0x80010203), QuoteColor.parseOne("rgba(1,2,3,0.5)"));
        assertNull(QuoteColor.parseOne("skydive"));
        assertNull(QuoteColor.parseOne("rgb(300,0,0)"));
        assertNull(QuoteColor.parseOne(""));
    }

    @Test
    public void backgroundKinds() {
        assertEquals(QuoteColor.KIND_TRANSPARENT, QuoteColor.parse("transparent").kind);
        assertEquals(QuoteColor.KIND_RANDOM, QuoteColor.parse("Random").kind);
        QuoteColor.Spec auto = QuoteColor.parse(QuoteColor.DEFAULT_SPEC);
        assertEquals(QuoteColor.KIND_AUTO_GRADIENT, auto.kind);
        assertEquals(0xFF292232, auto.from);
        QuoteColor.Spec gradient = QuoteColor.parse("red/#0000ff");
        assertEquals(QuoteColor.KIND_GRADIENT, gradient.kind);
        assertEquals(0xFFFF0000, gradient.from);
        assertEquals(0xFF0000FF, gradient.to);
        QuoteColor.Spec half = QuoteColor.parse("red/random");
        assertTrue(half.randomTo);
        assertFalse(half.randomFrom);
        assertNull(QuoteColor.parse("red/nope"));
        assertNull(QuoteColor.parse("a/b/c"));
        assertNull(QuoteColor.parse("//nope"));
        assertEquals(QuoteColor.KIND_AUTO_GRADIENT, QuoteColor.parseOrDefault("nope").kind);
    }

    @Test
    public void autoGradientMatchesRenderer() {
        // quote-api: colorLuminance(#292232, 0.35) = #372e44, colorLuminance(#292232, -0.15) = #231d2b
        int[] colors = QuoteColor.resolve(QuoteColor.parse("//#292232"), new Random(1));
        assertEquals("#372e44", QuoteColor.toHex(colors[0]));
        assertEquals("#231d2b", QuoteColor.toHex(colors[1]));
        int[] none = QuoteColor.resolve(QuoteColor.parse("transparent"), new Random(1));
        assertEquals(0, none[0]);
        int[] random = QuoteColor.resolve(QuoteColor.parse("random"), new Random(7));
        assertEquals(0xFF, random[0] >>> 24);
    }

    @Test
    public void lightAndContrast() {
        assertTrue(QuoteColor.isLight(0xFFFFFFFF));
        assertFalse(QuoteColor.isLight(0xFF292232));
        int fg = QuoteColor.ensureContrast(0xFFFFFF00, new int[]{0xFFFFFFFF}, 3);
        assertTrue(QuoteColor.contrastRatio(fg, 0xFFFFFFFF) >= 3);
        assertEquals(0xFFFF8E86, QuoteColor.ensureContrast(0xFFFF8E86, new int[]{0xFF000000}, 3));
        int[] hslBack = new int[]{QuoteColor.fromHsl(QuoteColor.toHsl(0xFF3391D4)[0], QuoteColor.toHsl(0xFF3391D4)[1], QuoteColor.toHsl(0xFF3391D4)[2])};
        assertEquals(0xFF3391D4, hslBack[0]);
    }

    @Test
    public void accents() {
        assertEquals(1, QuoteColor.accent(5, true).length);
        assertEquals(2, QuoteColor.accent(14, true).length); // the white stripe is dropped on a light bubble
        assertEquals(3, QuoteColor.accent(14, false).length);
        assertNull(QuoteColor.accent(21, false));
        assertEquals(3, QuoteColor.colorIndex(10));
        assertEquals(3, QuoteColor.colorIndex(-10));
        assertNotNull(QuoteColor.backdrop(0xFF372E44, 0xFF231D2B));
        assertTrue(QuoteColor.backdrop(0xFF372E44, 0xFF231D2B).dark);
        assertFalse(QuoteColor.backdrop(0xFFFFFFFF, 0xFFEEEEEE).dark);
    }
}
