package local.buildprintvoice;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.function.Consumer;

final class SpeechPhrases {
    // 20 ms at 16 kHz, mono, signed 16-bit little-endian PCM.
    static final int FRAME_BYTES = 640;
    private static final int PAUSE_FRAMES = 23;
    private static final int PRE_ROLL_FRAMES = 6;
    private static final int MAX_FRAMES = 750;
    private final Consumer<byte[]> emit;
    private final ArrayDeque<byte[]> preRoll = new ArrayDeque<>();
    private final ByteArrayOutputStream phrase = new ByteArrayOutputStream();
    private int silence;
    private int voiced;
    private boolean overflow;

    SpeechPhrases(Consumer<byte[]> emit) {
        this.emit = emit;
    }

    void accept(byte[] frame) {
        long squares = 0;
        for (int index = 0; index < frame.length; index += 2) {
            int sample = (frame[index] & 255) | (frame[index + 1] << 8);
            squares += (long) sample * sample;
        }
        boolean speech = squares >= (long) (frame.length / 2) * 260 * 260;
        if (!speech && voiced == 0) {
            if (preRoll.size() == PRE_ROLL_FRAMES) preRoll.removeFirst();
            preRoll.addLast(frame.clone());
            return;
        }
        if (voiced == 0) {
            preRoll.forEach(phrase::writeBytes);
            preRoll.clear();
        }
        if (speech) voiced++;
        silence = speech ? 0 : silence + 1;
        if (phrase.size() < FRAME_BYTES * MAX_FRAMES) phrase.writeBytes(frame);
        else overflow = true;
        if (silence >= PAUSE_FRAMES) finish();
    }

    void finish() {
        if (voiced >= 4 && !overflow) emit.accept(phrase.toByteArray());
        voiced = 0;
        silence = 0;
        overflow = false;
        phrase.reset();
        preRoll.clear();
    }
}
