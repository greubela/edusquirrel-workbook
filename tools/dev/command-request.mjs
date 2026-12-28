import {gunzipSync} from 'node:zlib';

// Decode the production transport before inspecting command models in browser fixtures.
export function readCommandRequest(request) {
  const body = request.postDataBuffer();
  return JSON.parse((request.headers()['content-encoding'] === 'gzip' ? gunzipSync(body) : body).toString('utf8'));
}

/** The body a backend sends for `command` that answered `value`: an ExecutionClientResponse of a success. */
export function commandResponse(command, value, classSimpleName = 'String') {
  const now = '2026-01-01T00:00:00.000000000Z';
  return JSON.stringify({timestamps: {timestampReceived: now, timestampStarted: now, timestampFinished: now},
    result: [1, {json: JSON.stringify(value), classSimpleName}], receivedExecutionCommand: command,
    additionalOutput: {loggerOut: '', loggerError: ''}});
}

/** The value a worker's or backend's `reply` carries as its success (the first `{json, classSimpleName}` in it), parsed;
  * undefined for a failure. */
export function commandResult(reply) {
  const find = value => {
    if (!value || typeof value !== 'object') return undefined;
    if (typeof value.json === 'string' && typeof value.classSimpleName === 'string') return JSON.parse(value.json);
    for (const child of Object.values(value)) { const found = find(child); if (found !== undefined) return found; }
    return undefined;
  };
  return find(reply);
}
