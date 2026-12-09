package app.retrogram.graph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PrivateChatsCodeTest {

    @Test
    public void pinMustBeFourDigits() {
        assertTrue(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, "0000"));
        assertTrue(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, "1234"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, "123"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, "12345"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, "12a4"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PIN, null));
    }

    @Test
    public void passwordNeedsFourCharacters() {
        assertTrue(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PASSWORD, "abcd"));
        assertTrue(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PASSWORD, "пароль"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PASSWORD, "abc"));
        assertFalse(PrivateChatsCode.isValid(PrivateChatsCode.TYPE_PASSWORD, "    "));
        assertFalse(PrivateChatsCode.isValid(7, "abcd"));
    }

    @Test
    public void hashVerifies() {
        String stored = PrivateChatsCode.hash("1234");
        assertTrue(stored.startsWith("v1$" + PrivateChatsCode.ITERATIONS + "$"));
        assertTrue(PrivateChatsCode.verify("1234", stored));
        assertFalse(PrivateChatsCode.verify("1235", stored));
        assertFalse(PrivateChatsCode.verify("", stored));
    }

    @Test
    public void saltMakesHashesDiffer() {
        assertNotEquals(PrivateChatsCode.hash("1234"), PrivateChatsCode.hash("1234"));
    }

    @Test
    public void fixedSaltIsDeterministic() {
        byte[] salt = new byte[16];
        assertEquals(PrivateChatsCode.hash("secret", salt, 10), PrivateChatsCode.hash("secret", salt, 10));
        assertTrue(PrivateChatsCode.verify("secret", PrivateChatsCode.hash("secret", salt, 10)));
    }

    @Test
    public void malformedStoredValueNeverMatches() {
        assertFalse(PrivateChatsCode.verify("1234", null));
        assertFalse(PrivateChatsCode.verify("1234", ""));
        assertFalse(PrivateChatsCode.verify("1234", "v1$abc$$"));
        assertFalse(PrivateChatsCode.verify("1234", "v2$10$AAAA$AAAA"));
        assertFalse(PrivateChatsCode.verify("1234", "v1$0$AAAA$AAAA"));
        assertFalse(PrivateChatsCode.verify("1234", "v1$10$***$AAAA"));
        assertFalse(PrivateChatsCode.verify(null, PrivateChatsCode.hash("1234")));
    }
}
