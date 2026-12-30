"""Offline sentence encoder. Only fixed intent labels leave this process."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

EXAMPLES = {
    'ORDER': ['我的包裹现在在哪里', '刚买的东西送出来了吗', '我下的单有进展吗', '骑手出发了吗'],
    'REFUND': ['退回的钱什么时候到账', '钱退到哪里了', '退的钱还没收到'],
    'HOURS': ['你们几点打烊', '店里现在还接单吗', '今天店铺几点开始做生意'],
    'PICKUP': ['到哪里去拿货', '自己去取应该去哪儿', '我去哪里领东西'],
    'DELIVERY': ['送到家要加多少费用', '满多少可以免费送上门', '送货怎么收费'],
    'COUPON': ['我的折扣券还有吗', '抵用券在哪里用', '我有几张代金券'],
    'PRODUCT': ['买点什么好', '有什么好吃的可以挑', '有什么值得买的'],
    'UNKNOWN': ['今天天气怎么样', '给我讲个故事', '你是谁', '我不明白', '谢谢再见', '这个怎么样'],
}
tokenizer = Tokenizer.from_file('tokenizer.json')
tokenizer.enable_padding()
options = ort.SessionOptions()
options.intra_op_num_threads = 2
session = ort.InferenceSession('model_quantized.onnx', options, providers=['CPUExecutionProvider'])


def encode(texts):
    batch = tokenizer.encode_batch(texts)
    feed = {k: np.array([getattr(row, attr) for row in batch], dtype=np.int64)
            for k, attr in [('input_ids','ids'), ('attention_mask','attention_mask'), ('token_type_ids','type_ids')]}
    cls = session.run(None,feed)[0][:,0,:]
    return cls / np.linalg.norm(cls,axis=1,keepdims=True)


labels = [key for key, phrases in EXAMPLES.items() for _ in phrases]
vectors = encode([phrase for phrases in EXAMPLES.values() for phrase in phrases])


def classify(text):
    similarities = vectors @ encode([text])[0]
    scores = sorted(((max(float(s) for s,k in zip(similarities,labels) if k==label),label)
                     for label in EXAMPLES), reverse=True)
    score, label = scores[0]
    if score < 0.70 or score - scores[1][0] < 0.035:
        label = 'UNKNOWN'
    return dict(intent=label, score=round(score,5), version='bge-zh-small-75c43b0-v1')


def retrieve(payload):
    # Encode public questions only. Do not cache withdrawn answers.
    query, docs = payload['query'], payload['questions']
    if not 0 < len(query) <= 100 or not 0 < len(docs) <= 32:
        raise ValueError()
    if not all(isinstance(q, str) and 0 < len(q) <= 120 for q in docs):
        raise ValueError()
    matrix = encode([query, *docs])
    scores = matrix[1:] @ matrix[0]
    best = int(scores.argmax())
    gap = float(scores[best] - np.partition(scores, -2)[-2]) if len(docs)>1 else 1.0
    return dict(index=best, score=float(scores[best]), gap=gap)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        self.send_response(200 if self.path=='/health' else 404)
        self.end_headers()

    def do_POST(self):
        length = int(self.headers.get('Content-Length','0'))
        if self.path not in ('/intent', '/retrieve') or not 0 < length <= (240 if self.path=='/intent' else 32768):
            return self.send_error(400)
        try:
            text = self.rfile.read(length).decode()
            result = classify(text) if self.path=='/intent' else retrieve(json.loads(text))
            answer = json.dumps(result, allow_nan=False).encode()
        except (ValueError, KeyError, TypeError):
            return self.send_error(400)
        self.send_response(200)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(answer)))
        self.end_headers()
        self.wfile.write(answer)


if __name__ == '__main__':
    HTTPServer(('0.0.0.0',8000),Handler).serve_forever()
