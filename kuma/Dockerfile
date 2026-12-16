# CoopPilot (Stage 3) - KUMA evaluation image. Java 21 (the project's version), Python runner pinned to KUMA 0.3.10.
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*
RUN python3 -m venv /opt/runner
ENV PATH="/opt/runner/bin:${PATH}"
WORKDIR /lesson
RUN python -m pip install --no-cache-dir "kuma-defuzex[otlp]==0.3.10"

# Optional: the Claude Code CLI, for COOPPILOT_LLM_PROVIDER=claude-cli with a CLAUDE_CODE_OAUTH_TOKEN
# (docker build --build-arg WITH_CLAUDE_CLI=1 ...). Not needed with an ANTHROPIC_API_KEY.
ARG WITH_CLAUDE_CLI=0
RUN if [ "$WITH_CLAUDE_CLI" = "1" ]; then curl -fsSL https://claude.ai/install.sh | bash \
    && ln -s /root/.local/bin/claude /usr/local/bin/claude; fi

COPY evaluate.py preflight.py java_session.py local_model.py ./
COPY requirement.md my-agent.jar /workspace/
ENV OTEL_TRACES_EXPORTER=otlp OTEL_METRICS_EXPORTER=none OTEL_LOGS_EXPORTER=none
ENV PYTHONUNBUFFERED=1
# The model: "claude" (Anthropic API, needs ANTHROPIC_API_KEY) by default; override with -e COOPPILOT_LLM_PROVIDER.
ENV COOPPILOT_LLM_PROVIDER=claude COOPPILOT_LLM_MODEL=claude-haiku-4-5
CMD ["python", "evaluate.py"]
