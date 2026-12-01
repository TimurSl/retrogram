package app.retrogram.unigif;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UnigifSenderTest {

    @Test
    public void documentProblemsAreRetriedAsUpload() {
        assertTrue(UnigifSender.shouldUploadInstead("FILE_REFERENCE_EXPIRED", 400));
        assertTrue(UnigifSender.shouldUploadInstead("FILE_REFERENCE_INVALID", 400));
        assertTrue(UnigifSender.shouldUploadInstead("FILEREF_EXPIRED", 400));
        assertTrue(UnigifSender.shouldUploadInstead("FILE_ID_INVALID", 400));
        assertTrue(UnigifSender.shouldUploadInstead("MEDIA_EMPTY", 400));
        assertTrue(UnigifSender.shouldUploadInstead("MEDIA_INVALID", 400));
        assertTrue(UnigifSender.shouldUploadInstead("DOCUMENT_INVALID", 400));
    }

    @Test
    public void serverErrorsAreRetriedAsUpload() {
        assertTrue(UnigifSender.shouldUploadInstead("INTERNAL", 500));
        assertTrue(UnigifSender.shouldUploadInstead(null, 500));
    }

    @Test
    public void errorsAnUploadWouldHitAgainAreNotRetried() {
        assertFalse(UnigifSender.shouldUploadInstead("CHAT_SEND_GIFS_FORBIDDEN", 403));
        assertFalse(UnigifSender.shouldUploadInstead("CHAT_WRITE_FORBIDDEN", 403));
        assertFalse(UnigifSender.shouldUploadInstead("SLOWMODE_WAIT_30", 420));
        assertFalse(UnigifSender.shouldUploadInstead("FLOOD_WAIT_5", 420));
        assertFalse(UnigifSender.shouldUploadInstead("PEER_FLOOD", 400));
        assertFalse(UnigifSender.shouldUploadInstead("USER_BANNED_IN_CHANNEL", 400));
        assertFalse(UnigifSender.shouldUploadInstead(null, 400));
    }
}
