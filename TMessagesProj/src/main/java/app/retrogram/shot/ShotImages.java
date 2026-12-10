package app.retrogram.shot;

import android.graphics.Bitmap;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;

import java.util.ArrayList;

/**
 * Loads the pictures a Quote photo needs (avatars, photos, thumbnails, stickers) through Telegram's own image loader,
 * from the cache or the network, and keeps private copies of the bitmaps so the memory cache can drop its own.
 * UI thread only.
 */
final class ShotImages {

    static final class Slot {
        Bitmap bitmap;
        ImageReceiver receiver;
    }

    private final ArrayList<Slot> slots = new ArrayList<>();
    private boolean released;
    private Runnable pending;

    /** Starts loading; null when there is nothing to load. */
    Slot add(ImageLocation image, String filter, ImageLocation thumb, String thumbFilter, Object parent, String ext) {
        if (image == null && thumb == null) {
            return null;
        }
        try {
            ImageReceiver receiver = new ImageReceiver();
            receiver.setAllowStartAnimation(false);
            receiver.setAllowDecodeSingleFrame(true);
            receiver.onAttachedToWindow();
            receiver.setImage(image, filter, thumb, thumbFilter, 0, ext, parent, 0);
            Slot slot = new Slot();
            slot.receiver = receiver;
            slots.add(slot);
            return slot;
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    /** Calls {@code done} once every picture is in, or after {@code timeoutMs} with what there is. */
    void whenLoaded(long timeoutMs, Runnable done) {
        final long until = System.currentTimeMillis() + timeoutMs;
        pending = new Runnable() {
            @Override
            public void run() {
                if (released || pending != this) {
                    return;
                }
                boolean all = true;
                for (Slot slot : slots) {
                    if (slot.receiver != null && !slot.receiver.hasImageLoaded()) {
                        all = false;
                        break;
                    }
                }
                if (all || System.currentTimeMillis() >= until) {
                    pending = null;
                    collect();
                    done.run();
                } else {
                    AndroidUtilities.runOnUIThread(this, 150);
                }
            }
        };
        AndroidUtilities.runOnUIThread(pending);
    }

    /** Whether some picture is still missing (it may come later from the network). */
    boolean missingAny() {
        for (Slot slot : slots) {
            if (slot.receiver != null && !slot.receiver.hasImageLoaded()) {
                return true;
            }
        }
        return false;
    }

    private void collect() {
        for (Slot slot : slots) {
            if (slot.receiver == null) {
                continue;
            }
            try {
                Bitmap b = slot.receiver.getBitmap();
                if (b != null && !b.isRecycled()) {
                    Bitmap copy = b.copy(Bitmap.Config.ARGB_8888, false);
                    if (copy != null) {
                        slot.bitmap = copy;
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }
    }

    void release() {
        released = true;
        if (pending != null) {
            AndroidUtilities.cancelRunOnUIThread(pending);
            pending = null;
        }
        for (Slot slot : slots) {
            if (slot.receiver != null) {
                slot.receiver.onDetachedFromWindow();
                slot.receiver = null;
            }
        }
    }
}
