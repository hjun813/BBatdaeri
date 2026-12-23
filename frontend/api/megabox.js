import { DomUtils, parseDocument } from "htmlparser2";

export function parseChart(html) {
  const page = parseDocument(html);
  const rows = DomUtils.findAll(
    el => el.name === "li" && el.attribs.name === "li_boxoRankList", page.children,
  );
  const films = new Map();
  for (const row of rows) {
    const poster = DomUtils.findOne(el =>
      el.name === "img" && el.attribs.class?.split(/\s+/).includes("poster"), row.children);
    const movie = DomUtils.findOne(el => /^\d+$/.test(el.attribs["rpst-movie-no"]), row.children);
    const id = movie?.attribs["rpst-movie-no"];
    const title = poster?.attribs.alt?.trim();
    const posterUrl = poster?.attribs.src;
    if (!id || !title || !posterUrl?.startsWith("https://img.megabox.co.kr/")) continue;
    films.set(id, { title, posterUrl, url: "https://www.megabox.co.kr/movie-detail?rpstMovieNo=" + id });
  }
  return [...films.values()];
}

export async function fetchChart() {
  const response = await fetch("https://www.megabox.co.kr/", {
    headers: { "Accept-Language": "ko-KR,ko;q=0.9" },
    signal: AbortSignal.timeout(6000),
  });
  if (!response.ok) throw new Error("HTTP " + response.status);
  const films = parseChart(await response.text());
  if (!films.length) throw new Error("No Megabox chart entries found");
  return films;
}

export default async function handler(req, res) {
  if (req.method !== "GET") return res.status(405).end();
  try {
    const films = await fetchChart();
    res.setHeader("Cache-Control", "public, max-age=300, s-maxage=1800, stale-while-revalidate=86400");
    return res.status(200).json({ films });
  } catch (error) {
    console.warn("Megabox chart unavailable", error.message);
    res.setHeader("Cache-Control", "no-store");
    return res.status(502).json({ films: [] });
  }
}
