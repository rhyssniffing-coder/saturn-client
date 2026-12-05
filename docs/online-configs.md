# Saturn online configs — Cloudflare free plan setup

The worker in `cloudflare/` hosts a tiny config-sync API on Cloudflare's free tier
(Workers + KV: 100k requests/day, 1 GB storage — more than enough for configs).

Configs are stored per config id (e.g. `mace`, `bedwars`). Anyone with the URL can
**download** a config; uploading/deleting requires a shared token so random people
can't overwrite your configs.

## What you need to do once (requires your login — the assistant can't do this part)

1. Go to <https://dash.cloudflare.com> and sign in (Google SSO with your account is fine).
2. Install Node.js if needed, then in a terminal:
   ```
   cd cloudflare
   npm install -g wrangler
   wrangler login
   ```
   (browser opens -> approve the login on your phone / Google)
3. Create the KV namespace:
   ```
   wrangler kv namespace create CONFIGS
   ```
4. Copy the `id` it prints into `cloudflare/wrangler.toml` (replace
   `REPLACE_WITH_YOUR_KV_NAMESPACE_ID`).
5. Set your upload token (choose a long random string):
   ```
   wrangler secret put TOKEN
   ```
6. Deploy:
   ```
   wrangler deploy
   ```
7. Note the URL it prints, e.g. `https://saturn-configs.<your-subdomain>.workers.dev`.

## API

| Endpoint | Method | Auth | Description |
|---|---|---|---|
| `/config/{id}` | GET | none | Download config JSON |
| `/config/{id}` | PUT | token | Upload config JSON (max 100 KB) |
| `/config/{id}` | DELETE | token | Delete a config |
| `/list` | GET | token | List stored configs |
| `/health` | GET | none | Ping |

Example:
```
curl -X PUT https://saturn-configs.example.workers.dev/config/mace \
     -H "X-Saturn-Token: <token>" -H "Content-Type: application/json" \
     --data-binary @autosave-26.3.json
```

## Next step (client)

Once the worker URL + token exist, the Saturn client gets an "Online configs"
section (URL + token settings, upload/download buttons in the config GUI).
That integration is tracked as the follow-up task after the worker is live.
