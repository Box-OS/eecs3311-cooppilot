# CoopPilot (Stage 3) - KUMA evaluation image. Java 21 (the project's version), Python runner pinned to KUMA 0.3.10.
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*
RUN python3 -m venv /opt/runner
ENV PATH="/opt/runner/bin:${PATH}"
WORKDIR /lesson
RUN python -m pip install --no-cache-dir "kuma-defuzex[otlp]==0.3.10"

# The model runs through the Claude Code CLI (claude -p) signed in with a subscription token passed at run time as
# CLAUDE_CODE_OAUTH_TOKEN (from `claude setup-token`); no token is ever stored in the image.
# Build with --build-arg WITH_CLAUDE_CLI=0 to skip it when using an ANTHROPIC_API_KEY instead.
ARG WITH_CLAUDE_CLI=1
RUN if [ "$WITH_CLAUDE_CLI" = "1" ]; then curl -fsSL https://claude.ai/install.sh | bash \
    && ln -s /root/.local/bin/claude /usr/local/bin/claude && claude --version; fi

COPY evaluate.py preflight.py java_session.py local_model.py ./
COPY requirement.md my-agent.jar /workspace/
ENV OTEL_TRACES_EXPORTER=otlp OTEL_METRICS_EXPORTER=none OTEL_LOGS_EXPORTER=none
ENV PYTHONUNBUFFERED=1
# The model: "claude-cli" (needs -e CLAUDE_CODE_OAUTH_TOKEN) by default; for the Anthropic API pass
# -e COOPPILOT_LLM_PROVIDER=claude -e ANTHROPIC_API_KEY.
ENV COOPPILOT_LLM_PROVIDER=claude-cli COOPPILOT_LLM_MODEL=claude-haiku-4-5
CMD ["python", "evaluate.py"]
