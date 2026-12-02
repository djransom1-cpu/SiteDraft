// The electrical tools (electrical.js, Dec 1): inch arguments to the app's own actions, checked against actions.json.
const assert = require("assert");
const E = require("../sitedraft/electrical.js");
const actions = require("../sitedraft/actions.json").actions;

const project = { scale: { ratio: 48 } }; // 4 px to the inch
const names = new Set(actions.map((a) => a.action));
const fieldsOf = (action, arg) => actions.find((a) => a.action === action).args.find((g) => g.name === arg).type.fields.map((f) => f.name);

// Whole floor, one room, one room with choices.
assert.deepStrictEqual(E.electricalActions(project, {}), [{ action: "ElectricalToCode", args: {} }]);
assert.deepStrictEqual(E.electricalActions(project, { x: "10'", y: 24 }), [{ action: "ElectricalToCode", args: { x: 480, y: 96 } }]);
const set = E.electricalActions(project, { x: 120, y: 120, light: "cans", pattern: "ring center", count: 8, per_switch: 4, under_cabinet: false });
assert.strictEqual(set[0].action, "SetRoomElectrical");
assert.strictEqual(set[0].args.opts.pattern, "RING_CENTER");
assert.strictEqual(set[0].args.opts.light, "CANS");
assert.strictEqual(set[0].args.opts.cans, 8);
assert.strictEqual(set[0].args.opts.perSwitch, 4);
assert.strictEqual(set[0].args.opts.underCab, 0);
assert.strictEqual(set[0].args.opts.threeWay, -1);
for (const k of Object.keys(set[0].args.opts)) assert.ok(fieldsOf("SetRoomElectrical", "opts").includes(k), `RoomElectrical has no ${k}`);
assert.throws(() => E.electricalActions(project, { light: "CANS" }), /need the room/);
assert.throws(() => E.electricalActions(project, { x: 1, y: 1, pattern: "zigzag" }), /pattern/);

// The Light layout tool: a room, or an area.
const room = E.lightLayoutActions(project, { x: 100, y: 50, count: 9, spacing: "5'", fixture: "can4" });
assert.deepStrictEqual(room, [{ action: "LayOutLights", args: { x: 400, y: 200, spec: { count: 9, spacingIn: 60, fixture: "Recessed Can 4\"" } } }]);
const area = E.lightLayoutActions(project, { x: 0, y: 0, x2: "12'", y2: "10'", rows: 2, columns: 3 });
assert.strictEqual(area[0].args.x2, 576);
assert.strictEqual(area[0].args.y2, 480);
for (const k of Object.keys(area[0].args.spec)) assert.ok(fieldsOf("LayOutLights", "spec").includes(k), `LightSpec has no ${k}`);
assert.throws(() => E.lightLayoutActions(project, { x: 0, y: 0, x2: 5 }), /both x2 and y2/);
for (const a of [...set, ...room, ...area]) assert.ok(names.has(a.action), `the app has no ${a.action}`);

// The switch card (Dec 2): a switch's lights, and a 3-way pair.
const legState = {
  elements: [
    { id: "s1", symbolName: "3-Way Switch" }, { id: "s2", symbolName: "3-Way Switch" }, { id: "s3", symbolName: "Switch" },
    { id: "c1", symbolName: "Recessed Can 6\"" }, { id: "c2", symbolName: "Recessed Can 6\"" }, { id: "c3", symbolName: "Recessed Can 6\"" },
  ],
  switchLegs: [{ switchId: "s1", deviceId: "c1" }, { switchId: "s1", deviceId: "c2" }, { switchId: "s2", deviceId: "s1" }],
};
assert.deepStrictEqual(E.switchLegActions(legState, { switch: "s3", lights: ["c3"] }), [{ action: "SetSwitchLegs", args: { switchId: "s3", deviceIds: ["c3"] } }]);
// s2 only has a traveler: adding to it adds to the pair's lights.
assert.deepStrictEqual(E.switchLegActions(legState, { switch: "s2", add: ["c3"], remove: ["c1"] })[0].args.deviceIds, ["c2", "c3"]);
assert.deepStrictEqual(E.switchLegActions(legState, { switch: "s3", three_way_with: "s1" }), [{ action: "ToggleSwitchLeg", args: { switchId: "s3", deviceId: "s1" } }]);
assert.throws(() => E.switchLegActions(legState, { switch: "c1", lights: [] }), /No switch/);
assert.throws(() => E.switchLegActions(legState, { switch: "s3", add: ["s1"] }), /not a light/);
assert.throws(() => E.switchLegActions(legState, { switch: "s3" }), /Say what/);
for (const a of E.switchLegActions(legState, { switch: "s3", lights: [], three_way_with: "s1" })) {
  assert.ok(names.has(a.action), `the app has no ${a.action}`);
  for (const k of Object.keys(a.args)) assert.ok(actions.find((x) => x.action === a.action).args.some((g) => g.name === k), `${a.action} has no ${k}`);
}

console.log("electrical tools: ok");
