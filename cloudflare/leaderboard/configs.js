/**
 * Online configs: checks, stores and lists them. worker.js calls this after it has confirmed who sent a request.
 * A config is only ever data: switches, numbers, colours, choices and keys of modules, and an own theme. Everything else is refused, so
 * nobody can hide text such as a server address in one, and other players never receive anything unexpected.
 */
import { cleanLook } from "./themes.js";

export const TAGS = ["sword", "mace", "crystal", "legit", "blatant"];
export const MAX_DATA = 128 * 1024;
const PER_PLAYER = 20;
const PAGE = 12;
const WAIT = 2000;
const TITLE = /^[A-Za-z0-9][A-Za-z0-9 _.-]{0,31}$/;
/** Shown to other players: plain characters on one line. */
const ABOUT = /^[ -~]{0,50}$/;
const MODULE = /^[A-Za-z][A-Za-z0-9]{0,63}$/;
/** "type:Name of the setting:1". Text settings are not on the list: they can hold private things. */
const SETTING = /^(boolean|number|mode|color|bind|bind-mode):[^\u0000-\u001f]{1,64}:\d{1,2}$/;
/** The own theme of a config: a name, who made it, its look, and where its picture is if it is shared as a theme. */
const THEME = { title: /^[A-Za-z0-9][A-Za-z0-9 _.-]{0,23}$/, author: /^[A-Za-z0-9_]{0,16}$/, online: /^([0-9a-f]{32})?$/ };
const CHOICE = /^[^\u0000-\u001f]{0,48}$/;
const HUD = { horizontal: "number", vertical: "number", size: "number", centered: "boolean" };

const object = (value) => value !== null && typeof value === "object" && !Array.isArray(value);
export const isId = (value) => typeof value === "string" && /^[0-9a-f]{32}$/.test(value);

/** Tags as one number, or -1 when one of them is unknown. */
export function tagBits(tags) {
  if (!Array.isArray(tags) || tags.length > TAGS.length) return -1;
  let bits = 0;
  for (const tag of tags) {
    const i = TAGS.indexOf(tag);
    if (i < 0) return -1;
    bits |= 1 << i;
  }
  return bits;
}

/** Builds the config again from the parts that are allowed, or gives null when anything else is in it. */
export function clean(text) {
  let root;
  try {
    root = JSON.parse(text);
  } catch {
    return null;
  }
  if (!object(root) || !object(root.modules) || !Number.isSafeInteger(root.version)) return null;
  if (typeof root.gameVersion !== "string" || !/^[A-Za-z0-9._-]{1,64}$/.test(root.gameVersion)) return null;
  if (Object.keys(root).some((key) => !["version", "gameVersion", "modules", "theme"].includes(key))) return null;
  const theme = root.theme === undefined ? undefined : cleanTheme(root.theme);
  if (theme === null) return null;
  const modules = {};
  const entries = Object.entries(root.modules);
  if (!entries.length || entries.length > 400) return null;
  for (const [name, data] of entries) {
    if (!MODULE.test(name) || !object(data) || typeof data.enabled !== "boolean" || !object(data.settings)) return null;
    if (Object.keys(data).some((key) => key !== "enabled" && key !== "settings" && key !== "hud")) return null;
    const settings = {};
    for (const [key, value] of Object.entries(data.settings)) {
      const type = SETTING.exec(key)?.[1];
      if (!type) return null;
      const good = type === "boolean" ? typeof value === "boolean"
        : type === "mode" || type === "bind-mode" ? typeof value === "string" && CHOICE.test(value)
        : Number.isInteger(value) && Math.abs(value) <= 2147483648;
      if (!good) return null;
      settings[key] = value;
    }
    modules[name] = { enabled: data.enabled, settings };
    if (data.hud !== undefined) {
      if (!object(data.hud) || Object.entries(data.hud).some(([key, value]) => typeof value !== (Object.hasOwn(HUD, key) ? HUD[key] : ""))) return null;
      modules[name].hud = data.hud;
    }
  }
  return JSON.stringify({ version: root.version, gameVersion: root.gameVersion, modules, theme });
}

function cleanTheme(theme) {
  if (!object(theme) || Object.keys(theme).length !== 4 || !object(theme.look)) return null;
  if (Object.entries(THEME).some(([key, form]) => typeof theme[key] !== "string" || !form.test(theme[key]))) return null;
  const look = cleanLook(JSON.stringify(theme.look));
  // Without the picture of a shared theme there is nothing to show behind the menu.
  if (!look || (look.scene === "picture") !== (theme.online !== "")) return null;
  return { title: theme.title, author: theme.author, online: theme.online, look };
}

export class Configs {
  constructor(sql) {
    this.sql = sql;
    sql.exec(`CREATE TABLE IF NOT EXISTS members (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, checked INTEGER NOT NULL, signed INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS configs (
        id TEXT PRIMARY KEY, uuid TEXT NOT NULL, title TEXT NOT NULL COLLATE NOCASE, public INTEGER NOT NULL, tags INTEGER NOT NULL,
        data TEXT NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL, UNIQUE (uuid, title));
      CREATE TABLE IF NOT EXISTS config_loads (id TEXT NOT NULL, uuid TEXT NOT NULL, PRIMARY KEY (id, uuid)) WITHOUT ROWID;
      CREATE INDEX IF NOT EXISTS by_updated ON configs (public, updated DESC);`);
    // The first version had no descriptions and didn't count loads.
    const columns = sql.exec("SELECT name FROM pragma_table_info('configs')").toArray().map((column) => column.name);
    if (!columns.includes("about")) sql.exec("ALTER TABLE configs ADD COLUMN about TEXT NOT NULL DEFAULT ''");
    if (!columns.includes("loads")) sql.exec("ALTER TABLE configs ADD COLUMN loads INTEGER NOT NULL DEFAULT 0");
    sql.exec("CREATE INDEX IF NOT EXISTS by_loads ON configs (public, loads DESC, updated DESC)");
  }

  /** One page of public configs. Every chosen tag has to be on a config, and the words in its title, description or author. */
  list(params) {
    const bits = tagBits((params.get("tags") ?? "").split(",").filter(Boolean));
    if (bits < 0) return { error: "bad request", status: 400 };
    const order = params.get("sort") === "new" ? "c.updated DESC, c.id" : "c.loads DESC, c.updated DESC, c.id";
    const words = "%" + (params.get("q") ?? "").trim().slice(0, 32).replace(/[\\%_]/g, "\\$&") + "%";
    const from = `FROM configs c JOIN members m ON m.uuid = c.uuid WHERE c.public = 1 AND (c.tags & ?1) = ?1
        AND (c.title LIKE ?2 ESCAPE '\\' OR c.about LIKE ?2 ESCAPE '\\' OR m.name LIKE ?2 ESCAPE '\\')`;
    const pages = Math.max(1, Math.ceil(this.sql.exec(`SELECT COUNT(*) AS n ${from}`, bits, words).one().n / PAGE));
    const page = Math.min(Math.max(Number.parseInt(params.get("page") ?? "0", 10) || 0, 0), pages - 1);
    const rows = this.sql.exec(`SELECT ${FIELDS} ${from} ORDER BY ${order} LIMIT ?3 OFFSET ?4`, bits, words, PAGE, page * PAGE).toArray();
    return { configs: rows.map(entry), page, pages };
  }

  mine(uuid) {
    return {
      configs: this.sql.exec(`SELECT ${FIELDS} FROM configs c JOIN members m ON m.uuid = c.uuid
        WHERE c.uuid = ? ORDER BY c.updated DESC`, uuid).toArray().map(entry),
      page: 0,
      pages: 1,
    };
  }

  /** A private config looks exactly like a missing one to everybody but its owner. */
  get(id, uuid) {
    const [row] = isId(id) ? this.sql.exec(`SELECT c.*, m.name FROM configs c JOIN members m ON m.uuid = c.uuid
        WHERE c.id = ? AND (c.public = 1 OR c.uuid = ?)`, id, uuid ?? "").toArray() : [];
    if (!row) return { error: "gone", status: 404 };
    // Every account counts once, and the owner not at all.
    if (uuid && uuid !== row.uuid && this.sql.exec("INSERT OR IGNORE INTO config_loads VALUES (?, ?)", id, uuid).rowsWritten > 0) {
      this.sql.exec("UPDATE configs SET loads = loads + 1 WHERE id = ?", id);
    }
    return { ...entry(row), data: row.data };
  }

  member(uuid) {
    return this.sql.exec("SELECT * FROM members WHERE uuid = ?", uuid).toArray()[0];
  }

  /** Same player and same title replaces the older one. */
  save(b, name, checked, bits, data) {
    const now = Date.now();
    const old = this.sql.exec("SELECT id, updated FROM configs WHERE uuid = ? AND title = ?", b.uuid, b.title).toArray()[0];
    const { n, last } = this.sql.exec("SELECT COUNT(*) AS n, MAX(updated) AS last FROM configs WHERE uuid = ?", b.uuid).one();
    if (last && now - last < WAIT) return { error: "too soon", status: 429 };
    if (!old && n >= PER_PLAYER) return { error: "too many", status: 409 };
    const id = old?.id ?? crypto.randomUUID().replaceAll("-", "");
    // Members without configs are only kept while an old request of theirs could still be repeated.
    this.sql.exec("DELETE FROM members WHERE signed < ? AND uuid NOT IN (SELECT uuid FROM configs) AND uuid NOT IN (SELECT uuid FROM themes)", now - 3600000);
    this.sql.exec("INSERT INTO members VALUES (?, ?, ?, ?) ON CONFLICT (uuid) DO UPDATE SET name = excluded.name, checked = excluded.checked, signed = excluded.signed",
      b.uuid, name, checked, b.time);
    this.sql.exec(`INSERT INTO configs (id, uuid, title, about, public, tags, data, created, updated) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET title = excluded.title, about = excluded.about, public = excluded.public,
        tags = excluded.tags, data = excluded.data, updated = excluded.updated`, id, b.uuid, b.title, b.about, b.public ? 1 : 0, bits, data, now, now);
    return { id };
  }

  remove(b) {
    this.sql.exec("UPDATE members SET signed = ? WHERE uuid = ?", b.time, b.uuid);
    const removed = this.sql.exec("DELETE FROM configs WHERE id = ? AND uuid = ?", b.id, b.uuid).rowsWritten > 0;
    if (removed) this.forget(b.id);
    return { removed };
  }

  removeAll(uuid) {
    for (const { id } of this.sql.exec("SELECT id FROM configs WHERE uuid = ?", uuid).toArray()) this.take(id);
  }

  /** Removes any config, for the person who runs the server. */
  take(id) {
    const removed = this.sql.exec("DELETE FROM configs WHERE id = ?", id).rowsWritten > 0;
    this.forget(id);
    return removed;
  }

  forget(id) {
    this.sql.exec("DELETE FROM config_loads WHERE id = ?", id);
  }
}

const FIELDS = "c.id, c.title, c.about, c.tags, c.public, c.loads, c.updated, m.name";
export const isAbout = (value) => typeof value === "string" && ABOUT.test(value);
export const isTitle = (value) => typeof value === "string" && TITLE.test(value) && !/[ .]$/.test(value);

function entry(row) {
  return { id: row.id, title: row.title, about: row.about, loads: row.loads, author: row.name, public: row.public === 1, tags: TAGS.filter((_, i) => row.tags & (1 << i)), updated: row.updated };
}
