import csv
import re
import sys
from pathlib import Path
import onnx_asr
import onnxruntime

root = Path(sys.argv[1])
options = onnxruntime.SessionOptions()
options.intra_op_num_threads = 4
options.inter_op_num_threads = 1
model = onnx_asr.load_model("nemo-parakeet-tdt-0.6b-v3", quantization="int8",
                           providers=["CPUExecutionProvider"], sess_options=options)
with (root / "phrases.tsv").open(encoding="utf-8-sig") as stream, (root / "results.tsv").open("w", encoding="utf-8", newline="") as out:
    writer = csv.writer(out, delimiter="\t")
    for index, relative, category, alias in csv.reader(stream, delimiter="\t"):
        transcript = model.recognize(str(root / f"{index}.wav")).strip()
        normalized = re.sub("[^a-z]+", " ", transcript.lower()).strip()
        expected = f"preview the {category} {alias} here"
        writer.writerow((relative, alias, transcript, "pass" if normalized == expected else "check"))
        out.flush()
