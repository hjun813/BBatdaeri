import test from "node:test";
import assert from "node:assert/strict";
import { parseChart } from "../api/megabox.js";
import { loadMovieGuide } from "../src/movieGuide.js";
import snapshot from "../src/megabox-snapshot.json" with { type: "json" };

const screenings = [{ title: "KOFA" }];
const empty = async () => ({ films: [], screenings });
const offline = async () => { throw new Error("offline"); };

test("only valid Megabox rows are included, in rank order without duplicates", () => {
  const row = id => `<li name="li_boxoRankList"><img class="poster" alt="A &amp; B"
    src="https://img.megabox.co.kr/a.jpg"><a rpst-movie-no="${id}"></a></li>`;
  const films = parseChart(row("20") + row("1") + row("20") + row("invalid")
    + row("4").replace("img.megabox.co.kr", "other.example"));
  assert.deepEqual(films.map(f => f.url.split("=")[1]), ["20", "1"]);
  assert.equal(films[0].title, "A & B");
});

test("a populated primary response skips the second request", async () => {
  let called = false;
  const guide = { films: [{ title: "primary" }], screenings };
  assert.equal(await loadMovieGuide(async () => guide, () => { called = true; }), guide);
  assert.equal(called, false);
});

test("secondary films preserve KOFA and survive a primary outage", async () => {
  const films = [{ title: "secondary" }];
  const secondary = async () => Response.json({ films });
  assert.deepEqual(await loadMovieGuide(empty, secondary), { films, screenings });
  assert.deepEqual(await loadMovieGuide(offline, secondary), { films, screenings: [] });
});

test("backup is dated and expires in seven days", async () => {
  const saved = Date.parse(snapshot.savedAt);
  assert.deepEqual(await loadMovieGuide(empty, offline, saved), { ...snapshot, screenings });
  assert.deepEqual(await loadMovieGuide(empty, offline, saved + 7 * 86400000), await empty());
});
