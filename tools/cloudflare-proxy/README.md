# Cloudflare Worker Proxy for EduSquirrel

This worker forwards `/api/llm/complete` requests to OpenAI and streams the
response back as plain text. The API key stays on the worker, not in the
browser.

> No EduSquirrel client code calls this proxy at the moment: the feedback demo asks the backend
> (`feedback-llm-request`), and the demo page's `eva-llm-proxy` meta tag, which names the existing
> `pytutorai-proxy` deployment, is not read.

Requires Node.js 18+, a Cloudflare account and an OpenAI API key.

## Deploy your own proxy

### 1. Install dependencies

```bash
cd tools/cloudflare-proxy
npm install
```

### 2. Log into Cloudflare

```bash
npx wrangler login
```

### 3. Store your OpenAI key as a Cloudflare secret

```bash
npx wrangler secret put OPENAI_API_KEY
```

Wrangler asks for the key at the prompt. The secret does not appear in this repo.

### 4. (Optional) Pick another model

Edit `wrangler.toml`:

```toml
[vars]
OPENAI_MODEL = "gpt-4o-mini"   # or "gpt-4o", "gpt-4-turbo", ...
```

### 5. Deploy

```bash
npm run deploy
```

Wrangler prints the worker URL:

```
Published edusquirrel-proxy (1.2s)
  https://edusquirrel-proxy.<your-subdomain>.workers.dev
```

### 6. Verify

```bash
curl https://edusquirrel-proxy.<your-subdomain>.workers.dev/health
```

Expected response:

```json
{ "ok": true, "hasKey": true, "model": "gpt-4o-mini" }
```

## Local development

```bash
npm run dev
```

Local server: http://localhost:8787

For local runs, store the key in a gitignored `.dev.vars` file:

```env
OPENAI_API_KEY=sk-...
```

Test:

```bash
curl -X POST http://localhost:8787/api/llm/complete \
  -H "Content-Type: application/json" \
  -d '{"prompt": "Say hello in one short sentence.", "systemPrompt": "Be concise."}'
```

## API reference

### `GET /health`

```json
{ "ok": true, "hasKey": true, "model": "gpt-4o-mini" }
```

### `POST /api/llm/complete`

Returns the model response as `text/plain`.

Simple request:
```json
{ "prompt": "What is 2+2?", "systemPrompt": "Answer briefly." }
```

Structured request used by EduSquirrel block feedback:
```json
{
  "llmPrompt": {
    "systemPrompt": "You are a tutor.",
    "workbookPrompt": "Exercise context...",
    "exercisePrompt": "Specific task...",
    "studentAnswer": "print('hello')"
  }
}
```

### `OPTIONS *`

CORS preflight (`Access-Control-Allow-Origin: *`).

## Troubleshooting

| Problem | Fix |
|---------|-----|
| `hasKey: false` after deploy | Run `npx wrangler secret put OPENAI_API_KEY` again |
| CORS errors in browser | Check the URL (no trailing slash, includes `/api/llm/complete`) |
| `OpenAI 401` in stream | Invalid/expired API key — rotate it |
| `OpenAI 429` in stream | OpenAI rate limit — switch to a cheaper model |
| Worker 522/524 | Upstream timeout — try a smaller model or shorter prompt |

