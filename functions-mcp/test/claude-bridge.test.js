// The app runs Claude's commands (bridge.js): which open copy gets a batch, what Claude gets back,
// and the MCP tools around it. An in-memory Firestore fake; a fake "app" answers the command.
const assert = require("assert");
const B = require("../sitedraft/bridge.js");

function makeDb() {
  const store = new Map();
  let n = 0;
  const clone = (d) => JSON.parse(JSON.stringify(d));
  const docRef = (p) => ({
    id: p.split("/").pop(), path: p,
    async get() { const d = store.get(p); return { id: p.split("/").pop(), exists: !!d, data: () => (d ? clone(d) : undefined) }; },
    async set(data, opts) { const d = clone(data); store.set(p, opts?.merge ? { ...(store.get(p) || {}), ...d } : d); },
    collection(name) { return colRef(p + "/" + name); },
  });
  const colRef = (p) => ({
    doc(id) { return docRef(p + "/" + (id || "auto" + String(++n).padStart(6, "0"))); },
    async get() {
      const docs = [];
      for (const [k, d] of store) {
        if (!k.startsWith(p + "/") || k.slice(p.length + 1).includes("/")) continue;
        docs.push({ id: k.split("/").pop(), data: () => clone(d) });
      }
      return { docs };
    },
  });
  return { store, collection: (name) => colRef(name) };
}

(async () => {
  const db = makeDb();
  const uid = "u1";
  const T0 = 10_000_000;
  let t = T0;
  const now = () => t;
  const dev = (id, v) => db.collection("users").doc(uid).collection("claudeDevices").doc(id).set(v);

  // Nothing open: a clear answer, nothing written.
  await assert.rejects(B.runActions(db, uid, { project: "Practice House", actions: [{ action: "Undo" }] }, { now, sleep: async () => {} }),
    /isn't open on any device/);

  // Tablet has the project open but was used earlier; desktop has it open and was used last; web is stale.
  await dev("tab", { device: "Android", project: "Practice House", lastActiveAt: T0 - 60_000, seenAt: T0 - 10_000 });
  await dev("pc", { device: "Desktop", project: "Practice House", lastActiveAt: T0 - 5_000, seenAt: T0 - 20_000 });
  await dev("web", { device: "Web", project: "Practice House", lastActiveAt: T0, seenAt: T0 - B.FRESH_MS - 1 });
  const list = await B.copies(db, uid, T0);
  assert.strictEqual(B.pick(list, "Practice House").id, "pc", "most recently used open copy with the project");
  assert.strictEqual(B.pick(list, "Other job").id, "pc", "none has it open: the last-used open copy opens it");
  const st = await B.status(db, uid, T0);
  assert.strictEqual(st.open.length, 2);
  assert.strictEqual(st.recentlyClosed[0].device, "Web");

  // The fake app: on its first check it finds the command meant for it and answers.
  const appAnswers = async () => {
    t += 500;
    const pc = (await db.collection("users").doc(uid).collection("claudeDevices").doc("pc").get()).data();
    if (!pc.pendingCommand) return;
    const ref = db.collection("users").doc(uid).collection("claudeCommands").doc(pc.pendingCommand);
    const cmd = (await ref.get()).data();
    assert.strictEqual(cmd.target, "pc");
    assert.strictEqual(cmd.status, "pending");
    assert.deepStrictEqual(JSON.parse(cmd.actions), [{ action: "AddWall", args: { lengthPx: 600 } }, { action: "Undo", args: {} }]);
    await ref.set({ status: "done", runBy: "Desktop", result: JSON.stringify({ ran: 2, of: 2, added: [] }) }, { merge: true });
  };
  const out = await B.runActions(db, uid, { project: "Practice House", actions: [{ action: "AddWall", args: { lengthPx: 600 } }, { action: "Undo" }] },
    { now, sleep: appAnswers });
  assert.strictEqual(out.status, "done");
  assert.strictEqual(out.ranOn, "Desktop");
  assert.strictEqual(out.result.ran, 2);
  const again = await B.commandStatus(db, uid, out.command);
  assert.strictEqual(again.status, "done");

  // The app doesn't answer in time: Claude is told it is waiting, with the command id.
  t = T0;
  await dev("pc", { device: "Desktop", project: "Practice House", lastActiveAt: T0 - 5_000, seenAt: T0 - 20_000 });
  const waiting = await B.runActions(db, uid, { project: "Practice House", actions: [{ action: "Undo" }], waitMs: 2000 },
    { now, sleep: async () => { t += 1000; } });
  assert.strictEqual(waiting.status, "pending");
  assert.ok(waiting.command && /command_status/.test(waiting.note));

  // view_picture (Nov 28): a lone Picture action goes to the app (not in the action list) and the PNG comes back.
  t = T0;
  await dev("pc", { device: "Desktop", project: "Practice House", lastActiveAt: T0 - 5_000, seenAt: T0 - 20_000 });
  const appDraws = async () => {
    t += 500;
    const pc = (await db.collection("users").doc(uid).collection("claudeDevices").doc("pc").get()).data();
    const ref = db.collection("users").doc(uid).collection("claudeCommands").doc(pc.pendingCommand);
    const cmd = (await ref.get()).data();
    assert.deepStrictEqual(JSON.parse(cmd.actions), [{ action: "Picture", args: { what: "S-4", maxPx: 900 } }]);
    await ref.set({ status: "done", runBy: "Desktop", result: JSON.stringify({ picture: { what: "S-4 Details", width: 900, height: 600, mimeType: "image/png", base64: "iVBORw0K" } }) }, { merge: true });
  };
  const pic = await B.picture(db, uid, { project: "Practice House", what: "S-4", maxPx: 900 }, { now, sleep: appDraws });
  assert.strictEqual(pic.status, "done");
  assert.strictEqual(pic.result.picture.what, "S-4 Details");

  // With the app's action list present, a wrong name is caught before anything is sent.
  if (B.hasActions()) {
    await assert.rejects(B.runActions(db, uid, { project: "Practice House", actions: [{ action: "MakeCoffee" }] }, { now, sleep: async () => {} }),
      /no action "MakeCoffee"/);
    assert.ok(B.listActions({ search: "wall" }).actions.length > 0);
    assert.ok(B.listActions({ action: "AddWall" }).args);
  } else {
    await assert.rejects(async () => B.listActions({}), /actions.json is missing/);
    console.log("(actions.json not generated yet: list checks skipped; the app's tests write it)");
  }

  console.log("claude-bridge tests passed");
})().catch((e) => { console.error(e); process.exit(1); });
