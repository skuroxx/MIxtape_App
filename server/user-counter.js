// Cloudflare Worker + D1. Setup:
// 1. Create a D1 database and run: CREATE TABLE users (id TEXT PRIMARY KEY, version TEXT, first TEXT, last TEXT);
// 2. Bind it to this Worker as DB, and add a secret named KEY.
// 3. Put the Worker URL in .env as INSTALL_COUNTER_URL=https://...
// Read your numbers: https://<worker>/?key=<KEY>
export default {
  async fetch(request, env) {
    if (request.method === "POST") {
      const { id, v } = await request.json().catch(() => ({}));
      if (!/^[0-9a-f-]{36}$/.test(id || "")) return new Response("bad request", { status: 400 });
      await env.DB.prepare(
        "INSERT INTO users VALUES (?1, ?2, date('now'), date('now')) ON CONFLICT(id) DO UPDATE SET version = ?2, last = date('now')"
      ).bind(id, String(v || "").slice(0, 32)).run();
      return new Response("ok");
    }
    if (!env.KEY || new URL(request.url).searchParams.get("key") !== env.KEY) {
      return new Response("not found", { status: 404 });
    }
    const row = await env.DB.prepare(
      "SELECT COUNT(*) total, COALESCE(SUM(last >= date('now','-30 day')),0) active30, COALESCE(SUM(last = date('now')),0) today FROM users"
    ).first();
    return Response.json(row);
  },
};
