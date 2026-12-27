"""Download the pinned model at image build time. Refuse different weights."""
import hashlib
from pathlib import Path
import sys
from urllib.request import urlopen

revision = '75c43b069aac4d136ba6bc1122f995fedcfd2781'
for name, digest in {
    'tokenizer.json': '48cea5d44424912a6fd1ea647bf4fe50b55ab8b1e5879c3275f80e339e8fae26',
    'onnx/model_quantized.onnx': '15b717c382bcb518ba457b93ea6850ede7f4f1cd8937454aa06972366cd19bcc',
}.items():
    with urlopen(f'{sys.argv[1]}/Xenova/bge-small-zh-v1.5/resolve/{revision}/{name}',timeout=90) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError(name)
    Path(Path(name).name).write_bytes(data)
