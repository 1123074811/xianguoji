FROM python:3.12-slim
WORKDIR /srv
RUN pip install --no-cache-dir --no-deps onnxruntime==1.20.1 numpy==2.2.6 tokenizers==0.22.2 flatbuffers==25.2.10 protobuf==5.29.5 packaging==24.2
COPY fetch.py .
ARG MODEL_SOURCE=https://huggingface.co
RUN python fetch.py "$MODEL_SOURCE"
COPY server.py .
USER 65534
HEALTHCHECK --interval=10s --timeout=3s --retries=6 CMD python -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8000/health',timeout=2)"
CMD ["python","-B","server.py"]
