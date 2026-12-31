/**
 * Saturn Client - Star Catcher leaderboard and online configs (Cloudflare Workers, free plan, one SQLite Durable Object).
 *
 *   GET  /top?player={uuid}  -> {total, top: [{rank, name, points, best, you}], you: {...} | null}
 *   POST /score              -> puts a player's score on the board
 *   POST /leave              -> takes the player off the board again
 *   GET  /configs?tags=sword,legit&q={words}&sort=new&page={n}
 *                               -> {configs: [{id, title, about, author, public, tags, loads, updated}], page, pages}, public ones only
 *   GET  /configs/get?id={id}  -> the same entry with its data, public ones only; a signed POST also counts the load
 *   POST /configs/save | mine | get | delete  -> a player's own configs, public and private
 *   GET  /themes?q={words}&sort=new&page={n} -> {themes: [{id, title, author, look, loads, updated}], page, pages}
 *   GET  /themes/picture?id={id}&small=1 -> the JPEG behind a theme
 *   POST /themes/save | delete | load | report -> shares a theme, takes it off, counts a load, reports it
 *   POST /admin              -> {"action": "remove" | "block" | "unblock", "name": "..."} or {"action": "remove-config" | "remove-theme" | "restore-theme", "id": "..."} or {"action": "hidden-themes"},
 *                               header X-Saturn-Token = secret ADMIN_TOKEN
 *
 * A score or config is signed with the player key that Mojang gives every signed-in Minecraft account, and Mojang's own signature
 * on that key ties it to the account. So nobody can post under someone else's name. The points themselves are counted
 * on the player's computer; the limits below only stop impossible numbers.
 */
import { DurableObject } from "cloudflare:workers";
import { Configs, MAX_DATA, clean, isAbout, isId, isTitle, tagBits } from "./configs.js";
import { MAX_PICTURE, MAX_SMALL, Themes, cleanLook, isJpeg, isThemeTitle } from "./themes.js";
import MOJANG_KEYS from "./mojang-keys.json";

const SHOWN = 100;
const MAX_BODY = 8 * 1024;
/** The data is JSON inside JSON, so its quotes take more room on the way. */
const MAX_CONFIG_BODY = MAX_DATA * 2 + MAX_BODY;
/** Pictures come as base64, which takes a third more room. */
const MAX_THEME_BODY = Math.ceil((MAX_PICTURE + MAX_SMALL) / 3) * 4 + MAX_BODY;
const CLOCK_ERROR = 10 * 60 * 1000;
const WAIT = 15 * 1000;
/** Points one star can give at most: 10, times 5 for gold, times 10 for the longest streak. */
const PER_STAR = 500;
/** Points one round of a game on the Gamble page can win at most. */
const PER_ROUND = 1000000;
/** Catching stars faster than this for a whole session is not possible. */
const STARS_PER_SECOND = 5;
const HEADERS = {
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
  "X-Content-Type-Options": "nosniff",
};

const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: HEADERS });
const bytes = (text) => Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
const count = (value) => Number.isSafeInteger(value) && value >= 0 && value <= 2147483647;

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    if (pathname === "/" || pathname === "/health") return json({ ok: true, service: "saturn-leaderboard" });
    return env.BOARD.get(env.BOARD.idFromName("main")).fetch(request);
  },
};

export class Board extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS scores (
        uuid TEXT PRIMARY KEY, name TEXT NOT NULL, checked INTEGER NOT NULL, points INTEGER NOT NULL, best INTEGER NOT NULL,
        caught INTEGER NOT NULL, signed INTEGER NOT NULL, updated INTEGER NOT NULL, rounds INTEGER NOT NULL DEFAULT 0);
      CREATE INDEX IF NOT EXISTS by_points ON scores (points DESC, updated);
      CREATE TABLE IF NOT EXISTS blocked (uuid TEXT PRIMARY KEY, name TEXT NOT NULL);`);
    // The first version of the board had no rounds.
    if (!this.sql.exec("SELECT 1 FROM pragma_table_info('scores') WHERE name = 'rounds'").toArray().length) {
      this.sql.exec("ALTER TABLE scores ADD COLUMN rounds INTEGER NOT NULL DEFAULT 0");
    }
    this.configs = new Configs(this.sql);
    this.themes = new Themes(this.sql);
    this.keys = MOJANG_KEYS;
    this.keysAsked = 0;
    this.top = null;
  }

  async fetch(request) {
    const url = new URL(request.url);
    try {
      if (url.pathname === "/top" && request.method === "GET") return json(this.board(url.searchParams.get("player") ?? ""));
      if (url.pathname === "/configs" && request.method === "GET") return answer(this.configs.list(url.searchParams));
      if (url.pathname === "/configs/get" && request.method === "GET") return answer(this.configs.get(url.searchParams.get("id")));
      if (url.pathname === "/themes" && request.method === "GET") return json(this.themes.list(url.searchParams));
      if (url.pathname === "/themes/picture" && request.method === "GET") {
        const picture = this.themes.picture(url.searchParams.get("id"), url.searchParams.get("small") === "1");
        if (!picture) return json({ error: "gone" }, 404);
        return new Response(picture, { headers: { "Content-Type": "image/jpeg", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
      }
      if (request.method !== "POST") return json({ error: "not found" }, 404);
      const limit = url.pathname === "/configs/save" ? MAX_CONFIG_BODY : url.pathname === "/themes/save" ? MAX_THEME_BODY : MAX_BODY;
      if (Number(request.headers.get("Content-Length")) > limit) return json({ error: "too large" }, 413);
      const text = await request.text();
      if (text.length > limit) return json({ error: "too large" }, 413);
      let body;
      try {
        body = JSON.parse(text);
      } catch {
        return json({ error: "not JSON" }, 400);
      }
      if (body === null || typeof body !== "object") return json({ error: "not JSON" }, 400);
      if (url.pathname === "/admin") return this.admin(request, body);
      if (url.pathname === "/score" || url.pathname === "/leave") return await this.signed(url.pathname.slice(1), body);
      if (/^\/configs\/(save|mine|get|delete)$/.test(url.pathname)) return answer(await this.config(url.pathname.slice(9), body));
      if (/^\/themes\/(save|delete|load|report)$/.test(url.pathname)) return answer(await this.theme(url.pathname.slice(8), body));
      return json({ error: "not found" }, 404);
    } catch (error) {
      console.error(error);
      return json({ error: "server error" }, 500);
    }
  }

  board(player) {
    const now = Date.now();
    if (!this.top || now - this.top.at > 5000) {
      this.top = {
        at: now,
        rows: this.sql.exec("SELECT uuid, name, points, best FROM scores ORDER BY points DESC, updated LIMIT ?", SHOWN).toArray(),
        total: this.sql.exec("SELECT COUNT(*) AS n FROM scores").one().n,
      };
    }
    const top = this.top.rows.map((row, i) => ({ rank: i + 1, name: row.name, points: row.points, best: row.best, you: row.uuid === player }));
    let you = top.find((row) => row.you) ?? null;
    if (!you && /^[0-9a-f-]{36}$/.test(player)) {
      const [row] = this.sql.exec("SELECT name, points, best, updated FROM scores WHERE uuid = ?", player).toArray();
      if (row) {
        const above = this.sql.exec("SELECT COUNT(*) AS n FROM scores WHERE points > ? OR (points = ? AND updated < ?)", row.points, row.points, row.updated).one().n;
        you = { rank: above + 1, name: row.name, points: row.points, best: row.best, you: true };
      }
    }
    return { total: this.top.total, top, you };
  }

  async signed(action, b) {
    if (![b.points, b.best, b.caught, b.rounds].every(count)) return json({ error: "bad request" }, 400);
    const refused = await this.refused(b, ["saturn-leaderboard-v2", action, b.uuid, b.name, b.points, b.best, b.caught, b.rounds, b.time]);
    if (refused) return answer(refused);

    const now = Date.now();
    const [old] = this.sql.exec("SELECT * FROM scores WHERE uuid = ?", b.uuid).toArray();
    if (old && b.time <= old.signed) return json({ error: "old request" }, 409);
    if (action === "leave") {
      this.sql.exec("DELETE FROM scores WHERE uuid = ?", b.uuid);
      this.top = null;
      return json(this.board(b.uuid));
    }
    if (old && now - old.updated < WAIT) return json({ error: "too soon" }, 429);
    if (b.points > b.caught * PER_STAR + b.rounds * PER_ROUND || b.best > b.caught) return json({ error: "impossible score" }, 422);
    if (old && b.caught - old.caught > ((now - old.updated) / 1000 + 60) * STARS_PER_SECOND) return json({ error: "impossible score" }, 422);
    if (old && b.rounds - old.rounds > (now - old.updated) / 1000 + 60) return json({ error: "impossible score" }, 422);

    let name = old?.name, checked = old?.checked ?? 0;
    if (!old || !checked || b.name !== old.name) {
      const real = await this.realName(b.uuid);
      if (real) [name, checked] = [real, 1];
      else if (!this.sql.exec("SELECT 1 FROM scores WHERE name = ? COLLATE NOCASE AND uuid <> ?", b.name, b.uuid).toArray().length) [name, checked] = [b.name, 0];
      else if (!old) return json({ error: "name taken" }, 409);
    }
    this.sql.exec(`INSERT INTO scores (uuid, name, checked, points, best, caught, rounds, signed, updated) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (uuid) DO UPDATE SET name = excluded.name, checked = excluded.checked,
        points = excluded.points, best = MAX(best, excluded.best), caught = MAX(caught, excluded.caught), rounds = MAX(rounds, excluded.rounds), signed = excluded.signed, updated = excluded.updated`,
      b.uuid, name, checked, b.points, b.best, b.caught, b.rounds, b.time, now);
    this.top = null;
    return json(this.board(b.uuid));
  }

  async config(action, b) {
    const title = b.title ?? "", about = b.about ?? "", id = b.id ?? "", data = b.data ?? "", tags = b.tags ?? [];
    const bits = tagBits(tags);
    if (bits < 0 || typeof data !== "string" || data.length > MAX_DATA) return { error: data.length > MAX_DATA ? "too large" : "bad request", status: 400 };
    if (!isAbout(about)) return { error: "bad request", status: 400 };
    if (action === "save" ? !isTitle(title) || typeof b.public !== "boolean" : action !== "mine" && !isId(id)) return { error: "bad request", status: 400 };
    const refused = await this.refused(b, ["saturn-config-v2", action, b.uuid, b.name, b.time, id, title, about, b.public === true ? "public" : "private",
      tags.join(","), await sha256(data)]);
    if (refused) return refused;
    if (action === "mine") return this.configs.mine(b.uuid);
    if (action === "get") return this.configs.get(id, b.uuid);

    const stored = action === "save" ? clean(data, b.public) : null;
    if (action === "save" && !stored) return { error: "not a config", status: 422 };
    const { member, name, checked, error } = await this.member(b, action === "save");
    if (error) return { error, status: 409 };
    // Nothing below waits, so two requests of one player can't pass this check together.
    if (member && b.time <= member.signed) return { error: "old request", status: 409 };
    return action === "delete" ? this.configs.remove(b) : this.configs.save({ ...b, about }, name, checked, bits, stored);
  }

  /** Who sent it. When something is put online, the name is checked with Mojang if it is new. */
  async member(b, saving) {
    let member = this.configs.member(b.uuid);
    let name = member?.name, checked = member?.checked ?? 0;
    if (saving && (!checked || b.name !== name)) {
      const real = await this.realName(b.uuid);
      if (real) [name, checked] = [real, 1];
      else if (!this.sql.exec("SELECT 1 FROM members WHERE name = ? COLLATE NOCASE AND uuid <> ?", b.name, b.uuid).toArray().length) [name, checked] = [b.name, 0];
      else if (!member) return { error: "name taken" };
      member = this.configs.member(b.uuid);
    }
    return { member, name, checked };
  }

  async theme(action, b) {
    const title = b.title ?? "", id = b.id ?? "", look = b.look ?? "";
    if (typeof look !== "string" || look.length > 1000) return { error: "bad request", status: 400 };
    if (action === "save" ? !isThemeTitle(title) || (id !== "" && !isId(id)) : !isId(id)) return { error: action === "save" ? "bad title" : "bad request", status: 400 };
    let full, small;
    try {
      full = bytes(b.picture ?? "");
      small = bytes(b.small ?? "");
    } catch {
      return { error: "bad request", status: 400 };
    }
    if (full.length > MAX_PICTURE || small.length > MAX_SMALL) return { error: "too large", status: 413 };
    const refused = await this.refused(b, ["saturn-theme-v1", action, b.uuid, b.name, b.time, id, title,
      await sha256(look), await sha256(full), await sha256(small)]);
    if (refused) return refused;

    const clean = action === "save" ? cleanLook(look) : null, pictured = clean?.scene === "picture";
    if (action === "save") {
      if (!clean) return { error: "not a theme", status: 422 };
      if (pictured ? !isJpeg(full, 1920, 1200) || !isJpeg(small, 384, 384) : full.length + small.length > 0) return { error: "not a picture", status: 422 };
    }
    const { member, name, checked, error } = await this.member(b, action === "save");
    if (error) return { error, status: 409 };
    // Loads and reports count once per account, so sending one again changes nothing.
    if (action === "load") return this.themes.count(id, b.uuid);
    if (action === "report") return this.themes.report(id, b.uuid);
    if (member && b.time <= member.signed) return { error: "old request", status: 409 };
    return action === "delete" ? this.themes.remove(b) : this.themes.save(b, name, checked, clean, pictured ? full : null, small);
  }

  /** Why a signed request can't be accepted, or null when it really comes from that player. */
  async refused(b, parts) {
    if (typeof b.uuid !== "string" || typeof b.name !== "string" || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(b.uuid) || !/^[A-Za-z0-9_]{1,16}$/.test(b.name)
        || !Number.isSafeInteger(b.time) || !Number.isSafeInteger(b.expires)) {
      return { error: "bad request", status: 400 };
    }
    const now = Date.now();
    if (Math.abs(b.time - now) > CLOCK_ERROR) return { error: "clock", status: 400 };
    if (b.expires < now) return { error: "expired key", status: 403 };
    if (!(await this.fromPlayer(b, parts.join("\n")))) return { error: "signature", status: 403 };
    if (this.sql.exec("SELECT 1 FROM blocked WHERE uuid = ?", b.uuid).toArray().length) return { error: "blocked", status: 403 };
    return null;
  }

  /** Mojang signed the player's key for this account, and the player's key signed this request. */
  async fromPlayer(b, text) {
    let key, id, keySignature, signature;
    try {
      key = bytes(b.key);
      keySignature = bytes(b.keySignature);
      signature = bytes(b.signature);
    } catch {
      return false;
    }
    id = Uint8Array.from(b.uuid.replaceAll("-", "").match(/../g), (h) => parseInt(h, 16));
    const claim = new Uint8Array(24 + key.length);
    claim.set(id);
    new DataView(claim.buffer).setBigInt64(16, BigInt(b.expires));
    claim.set(key, 24);
    const mojang = () => Promise.all(this.keys.map((k) => verify(bytes(k), "SHA-1", keySignature, claim)));
    let known = (await mojang()).includes(true);
    if (!known && (await this.refreshKeys())) known = (await mojang()).includes(true);
    return known && verify(key, "SHA-256", signature, new TextEncoder().encode(text));
  }

  /** Mojang changes its keys now and then; asks for them again at most every ten minutes. */
  async refreshKeys() {
    if (Date.now() - this.keysAsked < 600000) return false;
    this.keysAsked = Date.now();
    const answer = await ask("https://api.minecraftservices.com/publickeys");
    const keys = answer?.playerCertificateKeys?.map((k) => k.publicKey).filter((k) => typeof k === "string");
    if (!keys?.length) return false;
    this.keys = [...new Set([...MOJANG_KEYS, ...keys])];
    return true;
  }

  async realName(uuid) {
    const answer = await ask("https://api.minecraftservices.com/minecraft/profile/lookup/" + uuid.replaceAll("-", ""));
    return typeof answer?.name === "string" && /^[A-Za-z0-9_]{1,16}$/.test(answer.name) ? answer.name : null;
  }

  admin(request, b) {
    const token = this.env.ADMIN_TOKEN;
    if (!token || request.headers.get("X-Saturn-Token") !== token) return json({ error: "unauthorized" }, 401);
    this.top = null;
    if (b.action === "unblock") {
      return json({ changed: this.sql.exec("DELETE FROM blocked WHERE name = ? COLLATE NOCASE", String(b.name)).rowsWritten > 0 });
    }
    if (b.action === "remove-config") return json({ changed: this.configs.take(String(b.id)) });
    if (b.action === "remove-theme") return json({ changed: this.themes.take(String(b.id)) });
    if (b.action === "restore-theme") return json({ changed: this.themes.restore(String(b.id)) });
    if (b.action === "hidden-themes") return json({ themes: this.themes.hidden() });
    if (b.action !== "remove" && b.action !== "block") return json({ changed: false });
    const rows = this.sql.exec(`SELECT uuid, name FROM scores WHERE name = ?1 COLLATE NOCASE
        UNION SELECT uuid, name FROM members WHERE name = ?1 COLLATE NOCASE`, String(b.name)).toArray();
    for (const row of rows) {
      this.sql.exec("DELETE FROM scores WHERE uuid = ?", row.uuid);
      if (b.action !== "block") continue;
      this.sql.exec("INSERT OR REPLACE INTO blocked VALUES (?, ?)", row.uuid, row.name);
      this.configs.removeAll(row.uuid);
      this.themes.removeAll(row.uuid);
    }
    return json({ changed: rows.length > 0 });
  }
}

/** Turns {error, status} or a plain result into a response. */
function answer({ status = 200, ...body }) {
  return json(body, status);
}

async function sha256(data) {
  const hash = await crypto.subtle.digest("SHA-256", typeof data === "string" ? new TextEncoder().encode(data) : data);
  return Array.from(new Uint8Array(hash), (b) => b.toString(16).padStart(2, "0")).join("");
}

async function verify(key, hash, signature, data) {
  try {
    const algorithm = { name: "RSASSA-PKCS1-v1_5", hash };
    return await crypto.subtle.verify(algorithm, await crypto.subtle.importKey("spki", key, algorithm, false, ["verify"]), signature, data);
  } catch {
    return false;
  }
}

async function ask(url) {
  try {
    const answer = await fetch(url, { headers: { "User-Agent": "saturn-leaderboard" }, signal: AbortSignal.timeout(4000) });
    return answer.ok ? await answer.json() : null;
  } catch {
    return null;
  }
}
