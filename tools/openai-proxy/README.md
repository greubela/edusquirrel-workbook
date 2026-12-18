# OpenAI Proxy

Local FastAPI proxy that calls OpenAI with a key the browser never sees, and serves the feedback demo's mini-ML
endpoints. The demo uses only the latter (`BlockFeedbackConfig.mlLogUrl`/`mlModelUrl`, `http://127.0.0.1:8000/api/ml/…`
by default); its LLM requests go through the backend (`feedback-llm-request`).

## Quick start

```bash
cd tools/openai-proxy
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

Create a local `.env` (NOT committed):

```bash
OPENAI_API_KEY=sk-...
OPENAI_MODEL=gpt-4o-mini
```

Run:

```bash
python app.py
```

Health check: http://localhost:8000/health

> Note: `/health` only reports whether a key is present (`hasKey`). It does not validate whether the key is correct.

## Deploying on a server

Configure it as above, start it on a public interface (`uvicorn app:app --host 0.0.0.0 --port 8000`) behind an HTTPS
reverse proxy, and point `BlockFeedbackConfig.mlLogUrl`/`mlModelUrl` at `https://YOUR_DOMAIN/api/ml/…`; otherwise the
demo reaches for `127.0.0.1` and fails on other machines.

### CORS (optional)

By default the proxy allows all origins. If you want to lock it down, edit
`tools/openai-proxy/app.py` and set `allow_origins` to your domain.

## Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| POST | /api/llm/complete | Main LLM endpoint (streaming text/plain) |
| POST | /chat | Alias for older clients |
| GET | /health | Health + key presence |
| POST | /api/ml/log-example | Append a JSONL training example |
| GET | /api/ml/model | Serve exported mini‑ML model JSON |

Logs are stored in:
- `tools/openai-proxy/chatlogs/`
- `tools/openai-proxy/ml-logs/`

## Request formats

**Simple**

```json
{
  "prompt": "prompt text",
  "systemPrompt": "Optional system prompt",
  "model": "gpt-4o-mini",
  "maxWords": 70
}
```

**Compatibility**

```json
{
  "llmPrompt": {
    "systemPrompt": "...",
    "workbookPrompt": "...",
    "exercisePrompt": "...",
    "studentAnswer": "..."
  }
}
```

## Configuration

### Proxy (`tools/openai-proxy/.env`)

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| OPENAI_API_KEY | yes | - | OpenAI API key |
| OPENAI_MODEL | no | gpt-4o-mini | Model name |
| UPSTREAM_TIMEOUT_S | no | 25 | Timeout for upstream OpenAI requests |
| HOST | no | 127.0.0.1 | Bind host for uvicorn |
| PORT | no | 8000 | Bind port for uvicorn |

> The proxy reads `.env` from `tools/openai-proxy/.env` and `tools/openai-proxy/.venv/.env` (via python-dotenv).

Each machine needs its own key in `.env`; never commit one.
