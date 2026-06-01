#!/usr/bin/env node

import crypto from "node:crypto";
import fs from "node:fs/promises";
import { existsSync } from "node:fs";
import { chromium } from "playwright";

const BLOCKED_EXTENSIONS = new Set([
  ".7z",
  ".bmp",
  ".csv",
  ".doc",
  ".docx",
  ".gif",
  ".jpeg",
  ".jpg",
  ".mp3",
  ".mp4",
  ".ods",
  ".odt",
  ".pdf",
  ".png",
  ".ppt",
  ".pptx",
  ".rar",
  ".svg",
  ".tar",
  ".tif",
  ".tiff",
  ".webp",
  ".xls",
  ".xlsx",
  ".zip",
]);

const TRACKING_PARAMS = new Set([
  "fbclid",
  "gclid",
  "utm_campaign",
  "utm_content",
  "utm_medium",
  "utm_source",
  "utm_term",
]);

function parseArgs(argv) {
  const args = {
    url: "https://cid-acad.ncku.edu.tw/index.php?Lang=zh-tw",
    sourceId: "cid-acad",
    sourceName: "教務處課務組",
    out: "data/crawled/cid-acad.raw.json",
    maxPages: 40,
    maxDepth: 2,
    maxChars: 12000,
    timeoutMs: 20000,
    mode: "auto",
  };

  for (let index = 0; index < argv.length; index += 1) {
    const key = argv[index];
    const value = argv[index + 1];
    if (!key.startsWith("--")) continue;
    index += 1;
    switch (key) {
      case "--url":
        args.url = value;
        break;
      case "--source-id":
        args.sourceId = value;
        break;
      case "--source-name":
        args.sourceName = value;
        break;
      case "--out":
        args.out = value;
        break;
      case "--max-pages":
        args.maxPages = Number.parseInt(value, 10);
        break;
      case "--max-depth":
        args.maxDepth = Number.parseInt(value, 10);
        break;
      case "--max-chars":
        args.maxChars = Number.parseInt(value, 10);
        break;
      case "--timeout-ms":
        args.timeoutMs = Number.parseInt(value, 10);
        break;
      case "--mode":
        args.mode = value;
        break;
      default:
        throw new Error(`Unknown argument: ${key}`);
    }
  }

  return args;
}

function normalizeUrl(input) {
  const url = new URL(input);
  url.hash = "";
  url.protocol = url.protocol.toLowerCase();
  url.hostname = url.hostname.toLowerCase();
  for (const key of [...url.searchParams.keys()]) {
    if (TRACKING_PARAMS.has(key)) {
      url.searchParams.delete(key);
    }
  }
  if (url.pathname === "") {
    url.pathname = "/";
  }
  return url.toString();
}

function sameHost(input, allowedHost) {
  return new URL(input).host.toLowerCase() === allowedHost.toLowerCase();
}

function blockedUrl(input) {
  const pathname = new URL(input).pathname.toLowerCase();
  for (const extension of BLOCKED_EXTENSIONS) {
    if (pathname.endsWith(extension)) {
      return true;
    }
  }
  return false;
}

function pageId(url) {
  return crypto.createHash("sha256").update(url).digest("hex").slice(0, 16);
}

function compactText(text, maxChars) {
  const compact = text
    .replace(/[ \t]+/g, " ")
    .replace(/\n{3,}/g, "\n\n")
    .split("\n")
    .map((line) => line.trim())
    .join("\n")
    .trim();
  return compact.length <= maxChars ? compact : compact.slice(0, maxChars).trimEnd();
}

function unique(values) {
  return [...new Set(values)];
}

async function extractLinks(page, baseUrl, allowedHost) {
  const hrefs = await page.$$eval("a[href]", (nodes) =>
    nodes.map((node) => node.getAttribute("href")),
  );
  const links = [];
  for (const href of hrefs) {
    if (!href) continue;
    let absolute;
    try {
      absolute = normalizeUrl(new URL(href, baseUrl).toString());
    } catch {
      continue;
    }
    const parsed = new URL(absolute);
    if (!["http:", "https:"].includes(parsed.protocol)) continue;
    if (!sameHost(absolute, allowedHost)) continue;
    if (blockedUrl(absolute)) continue;
    links.push(absolute);
  }
  return unique(links);
}

async function crawl(args) {
  if (args.mode === "fetch") {
    return crawlWithFetch(args);
  }
  if (args.mode === "playwright") {
    return crawlWithPlaywright(args);
  }
  try {
    return await crawlWithPlaywright(args);
  } catch (error) {
    console.warn(`[warn] Playwright unavailable, falling back to fetch mode: ${error.message}`);
    return crawlWithFetch(args);
  }
}

async function crawlWithPlaywright(args) {
  const startUrl = normalizeUrl(args.url);
  const allowedHost = new URL(startUrl).host;
  const generatedAt = new Date().toISOString();
  const queue = [{ url: startUrl, depth: 0 }];
  const queued = new Set([startUrl]);
  const visited = new Set();
  const pages = [];

  const browser = await chromium.launch({
    headless: true,
    executablePath: resolveChromiumExecutable(),
  });
  const context = await browser.newContext({
    acceptDownloads: false,
    javaScriptEnabled: true,
    locale: "zh-TW",
    extraHTTPHeaders: {
      "accept-language": "zh-TW,zh;q=0.9,en;q=0.5",
    },
    userAgent:
      "Mozilla/5.0 (compatible; NCKU-FAQ-Crawler/0.1; +https://cid-acad.ncku.edu.tw/index.php)",
  });

  await context.route("**/*", async (route) => {
    const request = route.request();
    const resourceType = request.resourceType();
    let requestUrl;
    try {
      requestUrl = normalizeUrl(request.url());
    } catch {
      await route.abort();
      return;
    }
    if (["image", "media", "font"].includes(resourceType)) {
      await route.abort();
      return;
    }
    const protocol = new URL(requestUrl).protocol;
    if (["http:", "https:"].includes(protocol) && !sameHost(requestUrl, allowedHost)) {
      await route.abort();
      return;
    }
    if (blockedUrl(requestUrl)) {
      await route.abort();
      return;
    }
    await route.continue();
  });

  const page = await context.newPage();
  page.on("download", async (download) => {
    await download.cancel();
  });

  while (queue.length > 0 && pages.length < args.maxPages) {
    const current = queue.shift();
    if (!current || visited.has(current.url)) continue;
    if (!sameHost(current.url, allowedHost) || blockedUrl(current.url)) continue;

    visited.add(current.url);
    try {
      await page.goto(current.url, {
        waitUntil: "networkidle",
        timeout: args.timeoutMs,
      });
      const title = (await page.title()).trim();
      const text = compactText(await page.locator("body").innerText({ timeout: args.timeoutMs }), args.maxChars);
      const links = await extractLinks(page, current.url, allowedHost);

      if (text) {
        pages.push({
          id: pageId(current.url),
          url: current.url,
          title,
          text,
          links,
          depth: current.depth,
          crawled_at: generatedAt,
        });
      }

      if (current.depth < args.maxDepth) {
        for (const link of links) {
          if (!queued.has(link) && !visited.has(link)) {
            queued.add(link);
            queue.push({ url: link, depth: current.depth + 1 });
          }
        }
      }
    } catch (error) {
      console.warn(`[warn] failed to crawl ${current.url}: ${error.message}`);
    }
  }

  await browser.close();

  return {
    source: {
      id: args.sourceId,
      name: args.sourceName,
      start_url: startUrl,
      allowed_host: allowedHost,
      max_pages: args.maxPages,
      max_depth: args.maxDepth,
      blocked_extensions: [...BLOCKED_EXTENSIONS].sort(),
    },
    generated_at: generatedAt,
    pages,
  };
}

async function crawlWithFetch(args) {
  const startUrl = normalizeUrl(args.url);
  const allowedHost = new URL(startUrl).host;
  const generatedAt = new Date().toISOString();
  const queue = [{ url: startUrl, depth: 0 }];
  const queued = new Set([startUrl]);
  const visited = new Set();
  const pages = [];

  while (queue.length > 0 && pages.length < args.maxPages) {
    const current = queue.shift();
    if (!current || visited.has(current.url)) continue;
    if (!sameHost(current.url, allowedHost) || blockedUrl(current.url)) continue;

    visited.add(current.url);
    try {
      const response = await fetch(current.url, {
        redirect: "follow",
        headers: {
          "accept-language": "zh-TW,zh;q=0.9,en;q=0.5",
          "user-agent":
            "Mozilla/5.0 (compatible; NCKU-FAQ-Crawler/0.1; +https://cid-acad.ncku.edu.tw/index.php)",
        },
        signal: AbortSignal.timeout(args.timeoutMs),
      });
      const contentType = response.headers.get("content-type") || "";
      if (!response.ok || !contentType.includes("text/html")) {
        continue;
      }
      const html = await response.text();
      const title = extractTitle(html);
      const links = extractLinksFromHtml(html, current.url, allowedHost);
      const text = compactText(htmlToText(html), args.maxChars);

      if (text) {
        pages.push({
          id: pageId(current.url),
          url: current.url,
          title,
          text,
          links,
          depth: current.depth,
          crawled_at: generatedAt,
        });
      }

      if (current.depth < args.maxDepth) {
        for (const link of links) {
          if (!queued.has(link) && !visited.has(link)) {
            queued.add(link);
            queue.push({ url: link, depth: current.depth + 1 });
          }
        }
      }
    } catch (error) {
      console.warn(`[warn] failed to fetch ${current.url}: ${error.message}`);
    }
  }

  return {
    source: {
      id: args.sourceId,
      name: args.sourceName,
      start_url: startUrl,
      allowed_host: allowedHost,
      max_pages: args.maxPages,
      max_depth: args.maxDepth,
      blocked_extensions: [...BLOCKED_EXTENSIONS].sort(),
      crawler_mode: "fetch",
    },
    generated_at: generatedAt,
    pages,
  };
}

function extractTitle(html) {
  const match = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
  return htmlEntityDecode(stripTags(match?.[1] || "")).trim();
}

function extractLinksFromHtml(html, baseUrl, allowedHost) {
  const links = [];
  const regex = /<a\b[^>]*\bhref\s*=\s*(["'])(.*?)\1/gi;
  let match;
  while ((match = regex.exec(html)) !== null) {
    try {
      const absolute = normalizeUrl(new URL(match[2], baseUrl).toString());
      const protocol = new URL(absolute).protocol;
      if (!["http:", "https:"].includes(protocol)) continue;
      if (!sameHost(absolute, allowedHost)) continue;
      if (blockedUrl(absolute)) continue;
      links.push(absolute);
    } catch {
      // Ignore malformed links.
    }
  }
  return unique(links);
}

function htmlToText(html) {
  const withoutNoise = html
    .replace(/<script\b[\s\S]*?<\/script>/gi, "\n")
    .replace(/<style\b[\s\S]*?<\/style>/gi, "\n")
    .replace(/<noscript\b[\s\S]*?<\/noscript>/gi, "\n");
  return htmlEntityDecode(stripTags(withoutNoise));
}

function stripTags(html) {
  return html
    .replace(/<\/(p|div|section|article|li|ul|ol|h[1-6]|br|tr|td|th)>/gi, "\n")
    .replace(/<[^>]+>/g, " ");
}

function htmlEntityDecode(text) {
  return text
    .replace(/&nbsp;/gi, " ")
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, "\"")
    .replace(/&#39;/gi, "'");
}

function resolveChromiumExecutable() {
  if (process.env.CHROMIUM_EXECUTABLE) {
    return process.env.CHROMIUM_EXECUTABLE;
  }
  const defaultPath = chromium.executablePath();
  if (existsSync(defaultPath)) {
    return defaultPath;
  }
  const fullChromiumPath = defaultPath
    .replace("chromium_headless_shell-", "chromium-")
    .replace("headless_shell", "chrome");
  if (existsSync(fullChromiumPath)) {
    return fullChromiumPath;
  }
  return defaultPath;
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const output = await crawl(args);
  await fs.mkdir(new URL(`file://${process.cwd()}/${args.out}`).pathname.split("/").slice(0, -1).join("/"), {
    recursive: true,
  });
  await fs.writeFile(args.out, `${JSON.stringify(output, null, 2)}\n`, "utf8");
  console.log(`wrote ${output.pages.length} pages to ${args.out}`);
}

main().catch((error) => {
  console.error(error.message);
  process.exit(1);
});
