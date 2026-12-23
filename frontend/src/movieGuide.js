import snapshot from "./megabox-snapshot.json" with { type: "json" };

export async function loadMovieGuide(api, request = fetch, now = Date.now()) {
  let guide;
  try {
    guide = await api("/movie-guide");
  } catch {
    guide = { films: [], screenings: [] };
  }
  if (guide.films.length) return guide;

  try {
    const response = await request("/api/megabox", { signal: AbortSignal.timeout(8000) });
    if (response.ok) {
      const { films } = await response.json();
      if (Array.isArray(films) && films.length) return { ...guide, films };
    }
  } catch {
    // Keep KOFA screenings even when the secondary source is unavailable.
  }
  const age = now - Date.parse(snapshot.savedAt);
  if (age < 0 || age >= 7 * 86400000) return guide;
  return { ...guide, films: snapshot.films, savedAt: snapshot.savedAt };
}
