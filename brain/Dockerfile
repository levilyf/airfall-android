FROM python:3.13-slim

ARG FREEFALL_COMMIT=67d375713405aab12cea4bc5eadab121d822af71
ENV PYTHONDONTWRITEBYTECODE=1
ENV PYTHONUNBUFFERED=1
WORKDIR /opt/freefall

RUN apt-get update \
    && apt-get install -y --no-install-recommends git ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && git init \
    && git remote add origin https://github.com/walidboulanouar/freefall.git \
    && git fetch --depth 1 origin ${FREEFALL_COMMIT} \
    && git checkout FETCH_HEAD \
    && pip install --no-cache-dir .

EXPOSE 8765

CMD ["sh", "-c", "exec freefall serve --host 0.0.0.0 --port 8765 --provider ${FREEFALL_PROVIDER:-openrouter:anthropic/claude-haiku-5.5} --decider ${FREEFALL_DECIDER:-local} --stt off"]
