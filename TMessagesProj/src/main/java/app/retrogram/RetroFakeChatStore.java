package app.retrogram;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

/**
 * State of the fake message creator ({@link RetroFakeChatActivity}): two made-up people, who is typing, and the
 * messages. Kept on this device only (a preferences entry plus the avatar pictures in the app's private files), so a
 * conversation is still there the next time the screen is opened.
 */
final class RetroFakeChatStore {

    /** Person shown in the header; their messages are incoming (left). */
    static final int THEM = 0;
    /** The other person; their messages are outgoing (right, with read checks). */
    static final int ME = 1;

    private static final String PREFS = "retro_fake_chat";
    private static final String KEY_STATE = "state";
    private static final String AVATAR_DIR = "retro_fake_chat";
    /** Avatars are stored as square JPEGs of this size. */
    private static final int AVATAR_SIZE = 320;
    /** Attached photos are stored as JPEGs whose longer side is at most this, like a sent photo. */
    private static final int PHOTO_SIZE = 1280;
    private static final String AVATAR_PREFIX = "avatar_";
    private static final String PHOTO_PREFIX = "photo_";

    static final class Person {
        String name = "";
        String status = "";
        /** Absolute path of the avatar picture, or empty for a letter avatar. */
        String avatar = "";
    }

    static final class Message {
        int author;
        /** The text, or the caption of a photo; may be empty for a photo. */
        String text;
        /** Unix time in seconds. */
        int date;
        /** Absolute path of the attached photo (a copy in the app's private files), or empty for a text message. */
        String photo = "";
        int photoWidth;
        int photoHeight;
        /**
         * The reaction each person put on the message ({@link #THEM}, {@link #ME}), or null: "e:" and an emoji, or "c:"
         * and a custom emoji document id.
         */
        final String[] reactions = new String[2];

        Message(int author, String text, int date) {
            this.author = author;
            this.text = text;
            this.date = date;
        }

        boolean hasPhoto() {
            return !TextUtils.isEmpty(photo);
        }

        boolean hasReactions() {
            return reactions[THEM] != null || reactions[ME] != null;
        }
    }

    /** A photo copied in by {@link #importPhoto}. */
    static final class Photo {
        final String path;
        final int width;
        final int height;

        Photo(String path, int width, int height) {
            this.path = path;
            this.width = width;
            this.height = height;
        }
    }

    final Person[] persons = {new Person(), new Person()};
    final ArrayList<Message> messages = new ArrayList<>();
    /** Who the input bar sends as: {@link #THEM} or {@link #ME}. */
    int sender = ME;

    private RetroFakeChatStore() {
    }

    static RetroFakeChatStore load(String defaultThemName, String defaultThemStatus, String defaultMyName) {
        RetroFakeChatStore store = new RetroFakeChatStore();
        store.persons[THEM].name = defaultThemName;
        store.persons[THEM].status = defaultThemStatus;
        store.persons[ME].name = defaultMyName;
        String json = prefs().getString(KEY_STATE, null);
        if (TextUtils.isEmpty(json)) {
            return store;
        }
        try {
            JSONObject root = new JSONObject(json);
            store.sender = root.optInt("sender", ME) == THEM ? THEM : ME;
            JSONArray persons = root.optJSONArray("persons");
            if (persons != null) {
                for (int i = 0; i < Math.min(2, persons.length()); i++) {
                    JSONObject p = persons.getJSONObject(i);
                    Person person = store.persons[i];
                    person.name = p.optString("name", person.name);
                    person.status = p.optString("status", person.status);
                    person.avatar = p.optString("avatar", "");
                    if (!TextUtils.isEmpty(person.avatar) && !new File(person.avatar).exists()) {
                        person.avatar = "";
                    }
                }
            }
            JSONArray messages = root.optJSONArray("messages");
            if (messages != null) {
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject m = messages.getJSONObject(i);
                    Message message = new Message(m.optInt("a") == THEM ? THEM : ME, m.optString("t"), m.optInt("d"));
                    String photo = m.optString("p", "");
                    if (!TextUtils.isEmpty(photo) && new File(photo).exists()) {
                        message.photo = photo;
                        message.photoWidth = m.optInt("pw", 500);
                        message.photoHeight = m.optInt("ph", 500);
                    } else if (TextUtils.isEmpty(message.text)) {
                        // A photo without a caption whose file is gone: nothing left to show.
                        continue;
                    }
                    for (int r = 0; r < 2; r++) {
                        String reaction = m.optString("r" + r, "");
                        message.reactions[r] = TextUtils.isEmpty(reaction) ? null : reaction;
                    }
                    store.messages.add(message);
                }
            }
        } catch (Exception e) {
            FileLog.e("Retrogram: could not read the fake chat", e);
        }
        return store;
    }

    void save() {
        try {
            JSONObject root = new JSONObject();
            root.put("sender", sender);
            JSONArray persons = new JSONArray();
            for (Person person : this.persons) {
                JSONObject p = new JSONObject();
                p.put("name", person.name);
                p.put("status", person.status);
                p.put("avatar", person.avatar);
                persons.put(p);
            }
            root.put("persons", persons);
            JSONArray messages = new JSONArray();
            for (Message message : this.messages) {
                JSONObject m = new JSONObject();
                m.put("a", message.author);
                m.put("t", message.text);
                m.put("d", message.date);
                if (message.hasPhoto()) {
                    m.put("p", message.photo);
                    m.put("pw", message.photoWidth);
                    m.put("ph", message.photoHeight);
                }
                for (int r = 0; r < 2; r++) {
                    if (message.reactions[r] != null) {
                        m.put("r" + r, message.reactions[r]);
                    }
                }
                messages.put(m);
            }
            root.put("messages", messages);
            prefs().edit().putString(KEY_STATE, root.toString()).apply();
        } catch (Exception e) {
            FileLog.e("Retrogram: could not save the fake chat", e);
        }
    }

    /** Decodes the picked picture, crops it to a centered square and stores it as the person's avatar. Off the UI thread. */
    static String importAvatar(Uri uri, int person) throws Exception {
        Context context = ApplicationLoader.applicationContext;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IllegalArgumentException("not an image");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        int side = Math.min(bounds.outWidth, bounds.outHeight);
        options.inSampleSize = 1;
        while (side / (options.inSampleSize * 2) >= AVATAR_SIZE) {
            options.inSampleSize *= 2;
        }
        Bitmap decoded;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            decoded = BitmapFactory.decodeStream(in, null, options);
        }
        if (decoded == null) {
            throw new IllegalArgumentException("not an image");
        }
        int crop = Math.min(decoded.getWidth(), decoded.getHeight());
        Bitmap square = Bitmap.createBitmap(AVATAR_SIZE, AVATAR_SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(square);
        Matrix matrix = new Matrix();
        float scale = AVATAR_SIZE / (float) crop;
        matrix.postTranslate(-(decoded.getWidth() - crop) / 2f, -(decoded.getHeight() - crop) / 2f);
        matrix.postScale(scale, scale);
        canvas.drawBitmap(decoded, matrix, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        decoded.recycle();

        // A new name each time, so image caches never show the previous picture.
        File file = new File(dir(), AVATAR_PREFIX + person + "_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            square.compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
        square.recycle();
        return file.getAbsolutePath();
    }

    /**
     * Copies a picked gallery photo into the app's private files, scaled down like a sent photo and turned upright, so the
     * message keeps it when the original is moved or deleted. Off the UI thread.
     *
     * @param orientation clockwise rotation in degrees the picture needs to be shown upright (0 for an edited picture,
     *                    which is saved upright)
     */
    static Photo importPhoto(String sourcePath, int orientation) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(sourcePath, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IllegalArgumentException("not an image");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        int longer = Math.max(bounds.outWidth, bounds.outHeight);
        options.inSampleSize = 1;
        while (longer / (options.inSampleSize * 2) >= PHOTO_SIZE) {
            options.inSampleSize *= 2;
        }
        Bitmap decoded = BitmapFactory.decodeFile(sourcePath, options);
        if (decoded == null) {
            throw new IllegalArgumentException("not an image");
        }
        float scale = Math.min(1f, PHOTO_SIZE / (float) Math.max(decoded.getWidth(), decoded.getHeight()));
        Matrix matrix = new Matrix();
        matrix.postScale(scale, scale);
        if (orientation % 360 != 0) {
            matrix.postRotate(orientation);
        }
        Bitmap result = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
        if (result != decoded) {
            decoded.recycle();
        }
        File file = new File(dir(), PHOTO_PREFIX + System.currentTimeMillis() + "_" + Math.abs(sourcePath.hashCode()) + ".jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            result.compress(Bitmap.CompressFormat.JPEG, 87, out);
        }
        Photo photo = new Photo(file.getAbsolutePath(), result.getWidth(), result.getHeight());
        result.recycle();
        return photo;
    }

    private static File dir() {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), AVATAR_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IllegalStateException("cannot create " + dir);
        }
        return dir;
    }

    /** Deletes avatar files that no person uses any more. */
    void cleanAvatars() {
        File[] files = new File(ApplicationLoader.applicationContext.getFilesDir(), AVATAR_DIR).listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            String path = file.getAbsolutePath();
            if (file.getName().startsWith(AVATAR_PREFIX) && !path.equals(persons[THEM].avatar) && !path.equals(persons[ME].avatar)) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    /** Deletes photo files that no message uses any more. */
    void cleanPhotos() {
        File[] files = new File(ApplicationLoader.applicationContext.getFilesDir(), AVATAR_DIR).listFiles();
        if (files == null) {
            return;
        }
        java.util.HashSet<String> used = new java.util.HashSet<>();
        for (Message message : messages) {
            if (message.hasPhoto()) {
                used.add(message.photo);
            }
        }
        for (File file : files) {
            if (file.getName().startsWith(PHOTO_PREFIX) && !used.contains(file.getAbsolutePath())) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
