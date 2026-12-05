/**
 * Saturn Client - online config sync (Cloudflare Workers free plan + KV).
 *
 * Endpoints:
 *   GET  /config/{id}          -> config JSON (public read)
 *   GET  /list                 -> {"configs":[{"id","updated"}]}   (needs token)
 *   PUT  /config/{id}          -> upload body JSON (needs token, max 100 KB)
 *   DELETE /config/{id}        -> remove (needs token)
 *
 * Auth: header "X-Saturn-Token" must equal the TOKEN variable/secret.
 * CORS: GET is open (client downloads), writes preflighted.
 */

const MAX_BODY = 100 * 1024;
const jsonHeaders = {
  "Content-Type": "application/json; charset=utf-8",
  "Access-Control-Allow-Origin": "*",
};

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: jsonHeaders });
}

function authorized(request, env) {
  const token = request.headers.get("X-Saturn-Token") || "";
  return env.TOKEN !== undefined && env.TOKEN !== "" && token === env.TOKEN;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, PUT, DELETE, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type, X-Saturn-Token",
          "Access-Control-Max-Age": "86400",
        },
      });
    }

    if (path === "/" || path === "/health") {
      return json({ ok: true, service: "saturn-configs" });
    }

    if (!env.CONFIGS) {
      return json({ error: "KV namespace CONFIGS is not bound" }, 500);
    }

    if (path === "/list" && request.method === "GET") {
      if (!authorized(request, env)) return json({ error: "unauthorized" }, 401);
      const list = await env.CONFIGS.list({ limit: 200 });
      const configs = [];
      for (const key of list.keys) {
        const meta = await env.CONFIGS.getWithMetadata(key.name);
        configs.push({ id: key.name.replace(/^config\//, ""), updated: meta.metadata?.updated ?? null });
      }
      return json({ configs });
    }

    const match = path.match(/^\/config\/([A-Za-z0-9_-]{1,64})$/);
    if (!match) return json({ error: "not found" }, 404);
    const id = match[1];
    const key = "config/" + id;

    if (request.method === "GET") {
      const value = await env.CONFIGS.get(key);
      if (value === null) return json({ error: "config not found" }, 404);
      return new Response(value, { status: 200, headers: jsonHeaders });
    }

    if (!authorized(request, env)) return json({ error: "unauthorized" }, 401);

    if (request.method === "PUT") {
      const body = await request.text();
      if (body.length === 0 || body.length > MAX_BODY) {
        return json({ error: "body must be 1-100 KB" }, 413);
      }
      try {
        JSON.parse(body);
      } catch (error) {
        return json({ error: "body is not valid JSON" }, 400);
      }
      await env.CONFIGS.put(key, body, {
        metadata: { updated: new Date().toISOString() },
      });
      return json({ ok: true, id, bytes: body.length });
    }

    if (request.method === "DELETE") {
      await env.CONFIGS.delete(key);
      return json({ ok: true, id });
    }

    return json({ error: "method not allowed" }, 405);
  },
};
