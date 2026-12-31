/**
 * Online themes: checks, stores and lists them. worker.js calls this after it has confirmed who sent a request.
 * A theme is five colors, choices from the lists below and at most one JPEG with a small version of it. Everything is
 * rebuilt or refused, so nobody can hide text or other files in one. Pictures can still show something they shouldn't:
 * every player can report a theme, and HIDE_AT reports from different accounts hide it.
 */
const SCENES = ["none", "skyline", "dream", "hex", "void", "press", "hole", "train", "tide", "lanterns", "rooftop", "storm",
  "lake", "grove", "volcano", "isles", "aurora", "picture"];
const SOUNDS = ["saturn", "felt", "crystal", "arcade", "keyboard", "bubbles", "silent"];
const COLORS = ["primary", "secondary", "tertiary", "base", "text"];
const NUMBERS = { dim: [0, 80], pitch: [70, 140], volume: [0, 100] };
export const MAX_PICTURE = 640 * 1024;
export const MAX_SMALL = 40 * 1024;
const PER_PLAYER = 10;
const PAGE = 12;
const WAIT = 2000;
const HIDE_AT = 3;
const TITLE = /^[A-Za-z0-9][A-Za-z0-9 _.-]{2,23}$/;

export const isThemeTitle = (value) => typeof value === "string" && TITLE.test(value) && !/[ .]$/.test(value);

/** Gives the look again with only what belongs in it, or null. */
export function cleanLook(text) {
  let look;
  try {
    look = JSON.parse(text);
  } catch {
    return null;
  }
  if (look === null || typeof look !== "object" || Array.isArray(look)) return null;
  const result = {};
  for (const key of COLORS) {
    if (typeof look[key] !== "string" || !/^#[0-9a-f]{6}$/.test(look[key])) return null;
    result[key] = look[key];
  }
  if (!SCENES.includes(look.scene) || !SOUNDS.includes(look.sounds) || typeof look.drift !== "boolean") return null;
  Object.assign(result, { scene: look.scene, sounds: look.sounds, drift: look.drift });
  for (const [key, [low, high]] of Object.entries(NUMBERS)) {
    if (!Number.isInteger(look[key]) || look[key] < low || look[key] > high) return null;
    result[key] = look[key];
  }
  return Object.keys(look).length === Object.keys(result).length ? result : null;
}

/** True for a plain JPEG of at most the given size: known parts only, no comments, no photo details, nothing after its end. */
export function isJpeg(data, maxWidth, maxHeight) {
  if (data.length < 100 || data[0] !== 0xff || data[1] !== 0xd8 || data[data.length - 2] !== 0xff || data[data.length - 1] !== 0xd9) return false;
  let at = 2, sized = false;
  while (at + 4 <= data.length) {
    if (data[at] !== 0xff) return false;
    const mark = data[at + 1], length = data[at + 2] << 8 | data[at + 3];
    if (length < 2 || at + 2 + length > data.length) return false;
    if (mark === 0xc0 || mark === 0xc2) {
      const height = data[at + 5] << 8 | data[at + 6], width = data[at + 7] << 8 | data[at + 8];
      if (sized || length < 11 || width < 16 || height < 16 || width > maxWidth || height > maxHeight) return false;
      sized = true;
    } else if (mark === 0xda) {
      return sized && endsOnce(data, at + 2 + length);
    } else if (mark === 0xe0 ? length !== 16 : mark !== 0xdb && mark !== 0xc4 && mark !== 0xdd) {
      return false;
    }
    at += 2 + length;
  }
  return false;
}

/** The mod writes pictures in one go, so after the picture data only the end mark may follow. */
function endsOnce(data, from) {
  for (let i = from; i < data.length - 2; i++) {
    if (data[i] === 0xff && data[i + 1] !== 0 && !(data[i + 1] >= 0xd0 && data[i + 1] <= 0xd7)) return false;
  }
  return true;
}

export class Themes {
  constructor(sql) {
    this.sql = sql;
    sql.exec(`CREATE TABLE IF NOT EXISTS themes (
        id TEXT PRIMARY KEY, uuid TEXT NOT NULL, title TEXT NOT NULL COLLATE NOCASE, look TEXT NOT NULL, pictured INTEGER NOT NULL,
        loads INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, updated INTEGER NOT NULL, UNIQUE (uuid, title));
      CREATE TABLE IF NOT EXISTS theme_pictures (id TEXT PRIMARY KEY, full BLOB NOT NULL, small BLOB NOT NULL);
      CREATE TABLE IF NOT EXISTS theme_loads (id TEXT NOT NULL, uuid TEXT NOT NULL, PRIMARY KEY (id, uuid)) WITHOUT ROWID;
      CREATE TABLE IF NOT EXISTS theme_reports (id TEXT NOT NULL, uuid TEXT NOT NULL, PRIMARY KEY (id, uuid)) WITHOUT ROWID;
      CREATE INDEX IF NOT EXISTS themes_by_loads ON themes (hidden, loads DESC, updated DESC);
      CREATE INDEX IF NOT EXISTS themes_by_updated ON themes (hidden, updated DESC);`);
  }

  list(params) {
    const order = params.get("sort") === "new" ? "t.updated DESC, t.id" : "t.loads DESC, t.updated DESC, t.id";
    const words = "%" + (params.get("q") ?? "").trim().slice(0, 32).replace(/[\\%_]/g, "\\$&") + "%";
    const from = `FROM themes t JOIN members m ON m.uuid = t.uuid WHERE t.hidden = 0 AND (t.title LIKE ?1 ESCAPE '\\' OR m.name LIKE ?1 ESCAPE '\\')`;
    const pages = Math.max(1, Math.ceil(this.sql.exec(`SELECT COUNT(*) AS n ${from}`, words).one().n / PAGE));
    const page = Math.min(Math.max(Number.parseInt(params.get("page") ?? "0", 10) || 0, 0), pages - 1);
    const rows = this.sql.exec(`SELECT t.id, t.title, t.look, t.loads, t.updated, m.name ${from} ORDER BY ${order} LIMIT ?2 OFFSET ?3`, words, PAGE, page * PAGE).toArray();
    return {
      themes: rows.map((row) => ({ id: row.id, title: row.title, author: row.name, look: JSON.parse(row.look), loads: row.loads, updated: row.updated })),
      page,
      pages,
    };
  }

  /** The JPEG of a theme that isn't hidden, or null. */
  picture(id, small) {
    const [row] = this.sql.exec(`SELECT p.${small ? "small" : "full"} AS data FROM theme_pictures p JOIN themes t ON t.id = p.id WHERE p.id = ? AND t.hidden = 0`, id ?? "").toArray();
    return row?.data ?? null;
  }

  /** Same player and same title replaces the older one. With the id of a theme it changes that one, also under a new title. */
  save(b, name, checked, look, full, small) {
    const now = Date.now();
    const titled = this.sql.exec("SELECT id, hidden FROM themes WHERE uuid = ? AND title = ?", b.uuid, b.title).toArray()[0];
    const named = this.sql.exec("SELECT id, hidden FROM themes WHERE uuid = ? AND id = ?", b.uuid, b.id ?? "").toArray()[0];
    if (titled && named && titled.id !== named.id) return { error: "title used", status: 409 };
    const old = named ?? titled;
    const { n, last } = this.sql.exec("SELECT COUNT(*) AS n, MAX(updated) AS last FROM themes WHERE uuid = ?", b.uuid).one();
    if (last && now - last < WAIT) return { error: "too soon", status: 429 };
    if (old?.hidden) return { error: "hidden", status: 403 };
    if (!old && n >= PER_PLAYER) return { error: "too many", status: 409 };
    const id = old?.id ?? crypto.randomUUID().replaceAll("-", "");
    this.sql.exec("INSERT INTO members VALUES (?, ?, ?, ?) ON CONFLICT (uuid) DO UPDATE SET name = excluded.name, checked = excluded.checked, signed = excluded.signed",
      b.uuid, name, checked, b.time);
    this.sql.exec(`INSERT INTO themes (id, uuid, title, look, pictured, created, updated) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET title = excluded.title,
        look = excluded.look, pictured = excluded.pictured, updated = excluded.updated`, id, b.uuid, b.title, JSON.stringify(look), full ? 1 : 0, now, now);
    this.sql.exec("DELETE FROM theme_pictures WHERE id = ?", id);
    if (full) this.sql.exec("INSERT INTO theme_pictures VALUES (?, ?, ?)", id, full, small);
    return { id };
  }

  /** Every account counts once, and the owner not at all. */
  count(id, uuid) {
    const [row] = this.sql.exec("SELECT uuid FROM themes WHERE id = ? AND hidden = 0", id).toArray();
    if (!row) return { error: "gone", status: 404 };
    if (row.uuid !== uuid && this.sql.exec("INSERT OR IGNORE INTO theme_loads VALUES (?, ?)", id, uuid).rowsWritten > 0) {
      this.sql.exec("UPDATE themes SET loads = loads + 1 WHERE id = ?", id);
    }
    return { ok: true };
  }

  report(id, uuid) {
    const [row] = this.sql.exec("SELECT uuid FROM themes WHERE id = ? AND hidden = 0", id).toArray();
    if (!row) return { error: "gone", status: 404 };
    if (row.uuid !== uuid) this.sql.exec("INSERT OR IGNORE INTO theme_reports VALUES (?, ?)", id, uuid);
    if (this.sql.exec("SELECT COUNT(*) AS n FROM theme_reports WHERE id = ?", id).one().n >= HIDE_AT) {
      this.sql.exec("UPDATE themes SET hidden = 1 WHERE id = ?", id);
    }
    return { ok: true };
  }

  /** A hidden theme stays, invisible, so that it can't be put up again under the same name. */
  remove(b) {
    this.sql.exec("UPDATE members SET signed = ? WHERE uuid = ?", b.time, b.uuid);
    const [row] = this.sql.exec("SELECT hidden FROM themes WHERE id = ? AND uuid = ?", b.id, b.uuid).toArray();
    if (row && !row.hidden) this.take(b.id);
    return { removed: row !== undefined };
  }

  removeAll(uuid) {
    for (const { id } of this.sql.exec("SELECT id FROM themes WHERE uuid = ?", uuid).toArray()) this.take(id);
  }

  /** Removes any theme, for the person who runs the server. */
  take(id) {
    const removed = this.sql.exec("DELETE FROM themes WHERE id = ?", id).rowsWritten > 0;
    for (const table of ["theme_pictures", "theme_loads", "theme_reports"]) this.sql.exec(`DELETE FROM ${table} WHERE id = ?`, id);
    return removed;
  }

  /** Shows a reported theme again and forgets the reports. */
  restore(id) {
    this.sql.exec("DELETE FROM theme_reports WHERE id = ?", id);
    return this.sql.exec("UPDATE themes SET hidden = 0 WHERE id = ? AND hidden = 1", id).rowsWritten > 0;
  }

  hidden() {
    return this.sql.exec("SELECT t.id, t.title, m.name AS author, t.pictured FROM themes t JOIN members m ON m.uuid = t.uuid WHERE t.hidden = 1").toArray();
  }
}
