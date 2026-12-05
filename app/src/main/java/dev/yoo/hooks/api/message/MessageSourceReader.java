package dev.yoo.hooks.api.message;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Read-only message source extraction; no Android, database writes or native class names. */
public final class MessageSourceReader {
    // Both verified native string readers use getShort() without an unsigned mask.
    private static final int MAX_STRING_BYTES = Short.MAX_VALUE;
    private static final int MIN_BUFFER_BYTES = 1 + 2 + 4 + 2 + 1;

    private MessageSourceReader() {}

    /** An existing nonblank textual source is authoritative over a persisted buffer. */
    public static String read(Object explicitSource, Object lvBuffer) {
        if (explicitSource instanceof CharSequence) {
            String source = explicitSource.toString();
            if (!source.trim().isEmpty()) return source;
        }
        return lvBuffer instanceof byte[] ? fromLvBuffer((byte[]) lvBuffer) : "";
    }

    /**
     * Read only the verified MsgInfo prefix: '{', string E, int F, string G, ... '}'.
     * G is msgSource in the supported 8.0.78/3180 and 8.0.80/3220 APKs. Native
     * ByteBuffer uses big endian and signed short string lengths. Reject malformed
     * lengths/UTF-8 instead of searching unrelated strings for XML-looking text.
     * Later fields are not parsed; the input array is never modified or retained.
     */
    public static String fromLvBuffer(byte[] buffer) {
        if (buffer == null || buffer.length < MIN_BUFFER_BYTES
                || buffer[0] != '{' || buffer[buffer.length - 1] != '}') return "";
        ByteBuffer bytes = ByteBuffer.wrap(buffer).asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN);
        bytes.position(1);
        bytes.limit(buffer.length - 1); // The final delimiter is never string payload.
        int firstLength = readLength(bytes);
        if (firstLength < 0 || bytes.remaining() < firstLength) return "";
        bytes.position(bytes.position() + firstLength);
        if (bytes.remaining() < Integer.BYTES + Short.BYTES) return "";
        bytes.position(bytes.position() + Integer.BYTES);
        int sourceLength = readLength(bytes);
        if (sourceLength <= 0 || bytes.remaining() < sourceLength) return "";
        bytes.limit(bytes.position() + sourceLength);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(bytes).toString();
        } catch (CharacterCodingException invalidUtf8) {
            return "";
        }
    }

    private static int readLength(ByteBuffer bytes) {
        if (bytes.remaining() < Short.BYTES) return -1;
        int length = bytes.getShort();
        return length >= 0 && length <= MAX_STRING_BYTES ? length : -1;
    }
}
