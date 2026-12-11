import argparse
from contextlib import redirect_stdout
from functools import lru_cache
import struct
import sys
from pathlib import Path
import wave

import numpy as np


ENGINES = ("parakeet", "whisper")
ENGINE_FILE = Path(__file__).with_name("speech-engine.txt")


def read_audio(path):
    with wave.open(str(path), "rb") as recording:
        if (recording.getframerate(), recording.getnchannels(), recording.getsampwidth()) != (16000, 1, 2):
            raise ValueError("Expected 16 kHz mono signed PCM")
        return np.frombuffer(recording.readframes(recording.getnframes()), dtype="<i2").astype(np.float32) / 32768


@lru_cache(maxsize=1)
def load_model(engine):
    if engine == "parakeet":
        import onnx_asr
        import onnxruntime

        options = onnxruntime.SessionOptions()
        options.intra_op_num_threads = 4
        options.inter_op_num_threads = 1
        return onnx_asr.load_model(
            "nemo-parakeet-tdt-0.6b-v3", quantization="int8",
            providers=["CPUExecutionProvider"], sess_options=options,
        )

    from faster_whisper import WhisperModel

    return WhisperModel("base.en", device="cpu", compute_type="int8")


def transcribe(engine, audio):
    if audio.size < 1280 or np.max(np.abs(audio)) < 0.002:
        return ""
    model = load_model(engine)
    if engine == "parakeet":
        return model.recognize(audio, sample_rate=16000).strip()
    segments, _ = model.transcribe(audio, beam_size=3, language="en", condition_on_previous_text=False)
    return " ".join(segment.text.strip() for segment in segments)


def serve(engine):
    source = sys.stdin.buffer
    output = sys.stdout.buffer
    with redirect_stdout(sys.stderr):
        load_model(engine)
        while header := source.read(4):
            (size,) = struct.unpack(">I", header)
            if size == 0 or size > 480000 or size % 2:
                raise ValueError("Invalid PCM frame size")
            pcm = source.read(size)
            if len(pcm) != size:
                raise EOFError("Incomplete PCM frame")
            audio = np.frombuffer(pcm, dtype="<i2").astype(np.float32) / 32768
            text = transcribe(engine, audio).encode("utf-8")
            output.write(struct.pack(">I", len(text)) + text)
            output.flush()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("audio", type=Path, nargs="?")
    parser.add_argument("--worker", action="store_true")
    parser.add_argument("--engine", choices=ENGINES)
    args = parser.parse_args()
    engine = args.engine
    if engine is None:
        engine = ENGINE_FILE.read_text(encoding="utf-8-sig").strip().lower() if ENGINE_FILE.is_file() else "parakeet"
    if engine not in ENGINES:
        parser.error(f"Invalid engine in {ENGINE_FILE.name}. Use parakeet or whisper.")
    if args.worker:
        serve(engine)
    elif args.audio is not None:
        print(transcribe(engine, read_audio(args.audio)))
    else:
        parser.error("Provide an audio file or --worker")


if __name__ == "__main__":
    main()
