import argparse
import csv
import re
from pathlib import Path

import onnx_asr
import onnxruntime


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path)
    parser.add_argument("--audio-dir", type=Path)
    parser.add_argument("--start", type=int, default=0)
    parser.add_argument("--stop", type=int)
    args = parser.parse_args()
    options = onnxruntime.SessionOptions()
    options.intra_op_num_threads = 4
    options.inter_op_num_threads = 1
    model = onnx_asr.load_model("nemo-parakeet-tdt-0.6b-v3", quantization="int8",
                               providers=["CPUExecutionProvider"], sess_options=options)
    audio = args.audio_dir or args.root
    args.root.mkdir(parents=True, exist_ok=True)
    with (audio / "phrases.tsv").open(encoding="utf-8-sig") as stream:
        phrases = list(csv.reader(stream, delimiter="\t"))
    with (args.root / "results.tsv").open("w", encoding="utf-8", newline="") as out:
        writer = csv.writer(out, delimiter="\t", lineterminator="\n")
        for index, file, alias, expected in phrases[args.start:args.stop]:
            transcript = model.recognize(str(audio / f"{index}.wav")).strip()
            words = re.sub("[^a-z]+", " ", transcript.lower()).strip()
            writer.writerow((file, alias, transcript, "pass" if words == expected.lower() else "check"))
            out.flush()


if __name__ == "__main__":
    main()
