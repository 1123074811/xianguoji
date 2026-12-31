FROM python:3.12-slim
RUN mkdir -p /ledger && chown 10001:10001 /ledger
COPY gateway.py /gateway.py
USER 10001:10001
HEALTHCHECK --interval=5s --timeout=2s --retries=8 CMD python -c "from urllib.request import urlopen; urlopen('http://127.0.0.1:8090/health',timeout=1)"
CMD ["python","-B","/gateway.py"]
