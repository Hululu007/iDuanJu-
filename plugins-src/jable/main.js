const MIRRORS = ["https://jable.tv"];
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36";

const VIDEO_SLUG = /\/videos\/([a-z0-9][a-z0-9-]{0,127})\/?$/i;
const CATEGORY_SLUG = /\/categories\/([^/?#]+)\/?$/;
const HLS_VAR = /\bhlsUrl\s*=\s*["'](https?:\/\/[^"']+\.m3u8[^"']*)["']/i;
const M3U8 = /https?:\/\/[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*/i;
const CF_TEXT = "just a moment";
const FALLBACK_CATEGORIES = [
  { id: "hot", name: "热门" },
  { id: "new", name: "最新" },
  { id: "chinese", name: "中文" },
  { id: "uncensored", name: "无码" }
];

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
    if (body.toLowerCase().indexOf(CF_TEXT) >= 0) throw host.error("E_CF_REQUIRED", "Jable 需要完成站点验证");
    throw host.error("E_HTTP", "Jable HTTP " + r.status);
  }
  if (r.status >= 400) throw host.error("E_HTTP", "Jable HTTP " + r.status);
  if (body.length < 512) throw host.error("E_PARSE", "Jable 返回内容过短");
  return body;
}

function videoOf(href) {
  const m = String(href || "").match(VIDEO_SLUG);
  return m ? m[1] : "";
}

function categoryOf(href) {
  const m = String(href || "").match(CATEGORY_SLUG);
  return m ? decodeURIComponent(m[1]) : "";
}

function itemOf(card) {
  const anchor = card.selectFirst("a");
  const slug = videoOf(attrOf(anchor, "abs:href") || attrOf(anchor, "href"));
  if (slug === "") return null;
  const img = card.selectFirst("img");
  const titleNode = card.selectFirst(".title") || card.selectFirst("h6");
  const title = clip(textOf(titleNode) || attrOf(img, "alt") || slug.toUpperCase(), 200);
  return {
    id: slug,
    title: title,
    cover: imageOf(card),
    remarks: clip(textOf(card.selectFirst(".label")), 32)
  };
}

function itemsOf(body) {
  const doc = host.html.parse(body, base() + "/");
  const cards = doc.select("div.video-img-box");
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
  const anchors = doc.select("a.page-link, a[data-parameters], a[href*='page=']");
  for (let i = 0; i < anchors.length && i < 200; i++) {
    const href = attrOf(anchors[i], "href");
    const params = attrOf(anchors[i], "data-parameters");
    const m1 = href.match(/[?&]page=([0-9]{1,7})/);
    const m2 = params.match(/[?&]page=([0-9]{1,7})/);
    const m3 = href.match(/\/page\/([0-9]{1,7})\//);
    const direct = parseInt(textOf(anchors[i]), 10);
    [m1, m2, m3].forEach(function (m) {
      if (m) {
        const n = parseInt(m[1], 10);
        if (n > max) max = n;
      }
    });
    if (!isNaN(direct) && direct > max && direct < 100000) max = direct;
  }
  return max;
}

function listUrl(page, category, keyword) {
  const p = page > 0 ? page : 1;
  if (keyword) return base() + "/search/" + encodeURIComponent(keyword) + "?page=" + p;
  if (category === "" || category === "new") return base() + "/latest-updates/?page=" + p;
  if (category === "hot") return base() + "/hot/?page=" + p;
  return base() + "/categories/" + encodeURIComponent(category) + "/?page=" + p;
}

async function catalog(page, category, keyword) {
  const p = page > 0 ? page : 1;
  const body = await fetchPage(listUrl(p, category, keyword));
  const items = itemsOf(body);
  const doc = host.html.parse(body, base() + "/");
  const hasMore = items.length > 0 && maxPageOf(doc, p) > p;
  if (items.length === 0) {
    if (keyword) return { items: [], page: p, hasMore: false };
    throw host.error("E_PARSE", "Jable 未返回目录内容，站点结构可能已变");
  }
  return { items: items, page: p, hasMore: hasMore };
}

async function categories() {
  const body = await fetchPage(base() + "/categories/");
  const doc = host.html.parse(body, base() + "/");
  const anchors = doc.select("a");
  const out = [];
  const seen = {};
  for (let i = 0; i < anchors.length && out.length < 120; i++) {
    const slug = categoryOf(attrOf(anchors[i], "abs:href") || attrOf(anchors[i], "href"));
    const name = clip(textOf(anchors[i].selectFirst("h4")) || textOf(anchors[i]), 48);
    if (slug === "" || name === "" || seen[slug]) continue;
    seen[slug] = true;
    out.push({ id: slug, name: name });
  }
  return out;
}

function mediaOf(body) {
  const v = String(body || "").match(HLS_VAR);
  if (v) return v[1];
  const direct = String(body || "").match(M3U8);
  return direct ? direct[0] : "";
}

function tagsOf(doc) {
  const anchors = doc.select("a");
  const tags = [];
  for (let i = 0; i < anchors.length && tags.length < 12; i++) {
    const slug = categoryOf(attrOf(anchors[i], "abs:href") || attrOf(anchors[i], "href"));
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
  const pageUrl = base() + "/videos/" + slug + "/";
  const body = await fetchPage(pageUrl);
  const doc = host.html.parse(body, base() + "/");
  const meta = metaOf(doc);
  const heading = doc.selectFirst("h1") || doc.selectFirst("h4");
  const title = clip(textOf(heading) || meta["og:title"] || meta["twitter:title"] || slug.toUpperCase(), 300);
  const cover = meta["og:image"] || meta["twitter:image"] || "";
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
      items = (await catalog(1, "hot", "")).items;
    } catch (e) {
      if (!failure.error) failure.error = e;
      items = [];
    }
    if (cats.length === 0 && items.length === 0) {
      if (failure.error) throw failure.error;
      throw host.error("E_PARSE", "Jable 首页没有取到任何内容");
    }
    return { categories: cats.length ? cats : FALLBACK_CATEGORIES, items: items };
  },

  async category(arg) {
    return await catalog(arg.page, String((arg && arg.id) || ""), "");
  },

  async search(arg) {
    const keyword = clean(arg && arg.keyword);
    if (keyword === "" || keyword.length > 120) throw host.error("E_NOT_FOUND", "Jable 搜索关键词无效");
    return await catalog(arg.page, "", keyword);
  },

  async detail(arg) {
    const slug = clean(arg && arg.id);
    if (!VIDEO_SLUG.test("/videos/" + slug + "/")) throw host.error("E_NOT_FOUND", "Jable 视频 ID 无效");
    return await detailOf(slug);
  },

  async play(arg) {
    const slug = clean((arg && (arg.episodeId || arg.id)) || "");
    if (!VIDEO_SLUG.test("/videos/" + slug + "/")) throw host.error("E_NOT_FOUND", "Jable 播放 ID 无效");
    const pageUrl = base() + "/videos/" + slug + "/";
    const body = await fetchPage(pageUrl);
    const url = mediaOf(body);
    if (url === "") throw host.error("E_PARSE", "Jable 页面里没有解析到播放地址");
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
