const MIRRORS = ["https://missav.live", "https://missav.ws", "https://missav123.com"];
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36";

const CARD_SLUG = /\/(?:dm[0-9]+\/)?cn\/([a-z0-9][a-z0-9._-]{0,127})\/?$/;
const GENRE_SLUG = /\/(?:dm[0-9]+\/)?cn\/genres\/([^/?#]+)\/?$/;
const M3U8 = /https?:\/\/[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*/i;
const PACKED = /eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('((?:[^'\\]|\\.)*)',([0-9]+),([0-9]+),'((?:[^'\\]|\\.)*)'\.split\('\|'\)/;
const CF_TEXT = "just a moment";

function base() {
  const picked = String((host.settings && host.settings.mirror) || "").trim().replace(/\/+$/, "");
  return MIRRORS.indexOf(picked) >= 0 ? picked : MIRRORS[0];
}

function clean(value) {
  return String(value === null || value === undefined ? "" : value).replace(/\s+/g, " ").trim();
}

function clip(value, limit) {
  const chars = Array.from(clean(value));
  return chars.length <= limit ? chars.join("") : chars.slice(0, limit).join("") + "…";
}

function textOf(node) {
  if (!node) return "";
  try {
    return clean(node.text());
  } catch (e) {
    return "";
  }
}

function attrOf(node, key) {
  if (!node) return "";
  try {
    return clean(node.attr(key));
  } catch (e) {
    return "";
  }
}

function imageOf(card) {
  const img = card.selectFirst("img");
  if (!img) return "";
  return attrOf(img, "data-src") || attrOf(img, "data-original") || attrOf(img, "abs:src") || attrOf(img, "src");
}

async function fetchPage(url) {
  const r = await host.http.request({
    url: url,
    headers: { "User-Agent": UA, Referer: base() + "/" },
    timeout: 20000
  });
  const body = String(r.body || "");
  if (r.status === 403 || r.status === 503) {
    if (body.toLowerCase().indexOf(CF_TEXT) >= 0) throw host.error("E_CF_REQUIRED", "MissAV 需要完成站点验证");
    throw host.error("E_HTTP", "MissAV HTTP " + r.status);
  }
  if (r.status >= 400) throw host.error("E_HTTP", "MissAV HTTP " + r.status);
  if (body.length < 512) throw host.error("E_PARSE", "MissAV 返回内容过短");
  return body;
}

function slugOf(href) {
  const m = String(href || "").match(CARD_SLUG);
  return m ? m[1] : "";
}

function genreOf(href) {
  const m = String(href || "").match(GENRE_SLUG);
  return m ? m[1] : "";
}

function itemOf(card) {
  const anchor = card.selectFirst("a");
  const slug = slugOf(attrOf(anchor, "abs:href") || attrOf(anchor, "href"));
  if (slug === "") return null;
  const titleNode = card.selectFirst(".my-2");
  const img = card.selectFirst("img");
  const title = clip(textOf(titleNode) || attrOf(img, "alt") || slug.toUpperCase(), 200);
  return {
    id: slug,
    title: title,
    cover: imageOf(card),
    remarks: clip(textOf(card.selectFirst("span.absolute")), 32)
  };
}

function itemsOf(body) {
  const doc = host.html.parse(body, base() + "/");
  const cards = doc.select("div.thumbnail.group");
  const items = [];
  const seen = {};
  for (let i = 0; i < cards.length && items.length < 200; i++) {
    const item = itemOf(cards[i]);
    if (!item || seen[item.id]) continue;
    seen[item.id] = true;
    items.push(item);
  }
  return items;
}

function maxPageOf(doc, page) {
  let max = page;
  const anchors = doc.select("a");
  for (let i = 0; i < anchors.length && i < 400; i++) {
    const href = attrOf(anchors[i], "href");
    const m = href.match(/[?&]page=([0-9]{1,7})/);
    if (m) {
      const n = parseInt(m[1], 10);
      if (n > max) max = n;
    }
  }
  return max;
}

function listUrl(page, category, keyword) {
  const p = page > 0 ? page : 1;
  if (keyword) return base() + "/cn/search/" + encodeURIComponent(keyword) + "?page=" + p;
  if (category) return base() + "/cn/genres/" + encodeURIComponent(category) + "?page=" + p;
  return base() + "/cn/new?page=" + p;
}

async function catalog(page, category, keyword) {
  const p = page > 0 ? page : 1;
  const body = await fetchPage(listUrl(p, category, keyword));
  const items = itemsOf(body);
  const doc = host.html.parse(body, base() + "/");
  const hasMore = items.length > 0 && maxPageOf(doc, p) > p;
  if (items.length === 0) {
    if (keyword) return { items: [], page: p, hasMore: false };
    throw host.error("E_PARSE", "MissAV 未返回目录内容，站点结构可能已变");
  }
  return { items: items, page: p, hasMore: hasMore };
}

async function categories() {
  const body = await fetchPage(base() + "/cn/genres");
  const doc = host.html.parse(body, base() + "/");
  const anchors = doc.select("a");
  const out = [];
  const seen = {};
  for (let i = 0; i < anchors.length && out.length < 120; i++) {
    const slug = genreOf(attrOf(anchors[i], "abs:href") || attrOf(anchors[i], "href"));
    const name = clip(textOf(anchors[i]), 48);
    if (slug === "" || name === "" || seen[slug]) continue;
    seen[slug] = true;
    out.push({ id: slug, name: name });
  }
  return out;
}

function mediaOf(body) {
  const direct = String(body || "").match(M3U8);
  if (direct) return direct[0];
  const packed = String(body || "").match(PACKED);
  if (!packed) return "";
  let unpacked = "";
  try {
    unpacked = host.codec.unpackPacker(packed[0]);
  } catch (e) {
    return "";
  }
  const hit = String(unpacked || "").match(M3U8);
  return hit ? hit[0] : "";
}

function tagsOf(doc) {
  const anchors = doc.select("a");
  const tags = [];
  for (let i = 0; i < anchors.length && tags.length < 12; i++) {
    const slug = genreOf(attrOf(anchors[i], "abs:href") || attrOf(anchors[i], "href"));
    const name = clip(textOf(anchors[i]), 24);
    if (slug === "" || name === "" || tags.indexOf(name) >= 0) continue;
    tags.push(name);
  }
  return tags;
}

function metaOf(doc) {
  const metas = doc.select("meta");
  const out = {};
  for (let i = 0; i < metas.length; i++) {
    const key = attrOf(metas[i], "property") || attrOf(metas[i], "name");
    const value = attrOf(metas[i], "content");
    if (key && value && !out[key]) out[key] = value;
  }
  return out;
}

async function detailOf(slug) {
  const pageUrl = base() + "/cn/" + slug;
  const body = await fetchPage(pageUrl);
  const doc = host.html.parse(body, base() + "/");
  const meta = metaOf(doc);
  const h1 = doc.selectFirst("h1");
  const title = clip(textOf(h1) || meta["og:title"] || meta["twitter:title"] || slug.toUpperCase(), 300);
  const cover = attrOf(doc.selectFirst("video"), "data-poster") || meta["og:image"] || meta["twitter:image"] || "";
  const desc = clip(meta["og:description"] || meta["description"] || "", 4000);
  return {
    title: title,
    cover: cover,
    desc: desc,
    tags: tagsOf(doc),
    lines: [{ name: "默认", episodes: [{ id: slug, name: "正片" }] }]
  };
}

export default {
  async home() {
    const failure = { error: null };
    let cats = [];
    try {
      cats = await categories();
    } catch (e) {
      failure.error = e;
      cats = [];
    }
    let items = [];
    try {
      items = (await catalog(1, "", "")).items;
    } catch (e) {
      if (!failure.error) failure.error = e;
      items = [];
    }
    if (cats.length === 0 && items.length === 0) {
      if (failure.error) throw failure.error;
      throw host.error("E_PARSE", "MissAV 首页没有取到任何内容");
    }
    return { categories: cats.length ? cats : [{ id: "new", name: "最新" }], items: items };
  },

  async category(arg) {
    const id = String((arg && arg.id) || "");
    if (id === "new") return await catalog(arg.page, "", "");
    return await catalog(arg.page, id, "");
  },

  async search(arg) {
    const keyword = clean(arg && arg.keyword);
    if (keyword === "" || keyword.length > 120) throw host.error("E_NOT_FOUND", "MissAV 搜索关键词无效");
    return await catalog(arg.page, "", keyword);
  },

  async detail(arg) {
    const slug = clean(arg && arg.id);
    if (!CARD_SLUG.test("/cn/" + slug)) throw host.error("E_NOT_FOUND", "MissAV 视频 ID 无效");
    return await detailOf(slug);
  },

  async play(arg) {
    const slug = clean((arg && (arg.episodeId || arg.id)) || "");
    if (!CARD_SLUG.test("/cn/" + slug)) throw host.error("E_NOT_FOUND", "MissAV 播放 ID 无效");
    const pageUrl = base() + "/cn/" + slug;
    const body = await fetchPage(pageUrl);
    const url = mediaOf(body);
    if (url === "") throw host.error("E_PARSE", "MissAV 页面里没有解析到播放地址");
    return {
      streams: [{
        name: "自动",
        url: url,
        format: "hls",
        headers: { Referer: pageUrl, "User-Agent": UA }
      }]
    };
  }
};
