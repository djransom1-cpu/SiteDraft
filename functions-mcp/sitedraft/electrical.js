/**
 * Electrical tools (Dan, Dec 1): Electrical to code and the Light layout tool run in the open app (ElectricalCode.kt),
 * so these only turn inch arguments into the app's own actions (ElectricalToCode, SetRoomElectrical, LayOutLights).
 */
const M = require("./model");

const PATTERNS = ["GRID", "RING", "RING_CENTER", "ROW"];
const LIGHTS = ["CANS", "CENTER", "FAN", "PENDANTS", "VANITY", "NONE"];
const ROOM_TYPES = ["KITCHEN", "DINING", "LIVING", "FAMILY", "BEDROOM", "OFFICE", "BATH", "HALL", "FOYER", "CLOSET", "PANTRY",
  "LAUNDRY", "GARAGE", "UTILITY", "BASEMENT", "OTHER"];
const FIXTURES = { can6: "Recessed Can 6\"", can4: "Recessed Can 4\"", ceiling: "Ceiling Light", pendant: "Pendant Light" };

function inches(v, what) {
  const x = M.parseLength(v);
  if (x === null || x === undefined || Number.isNaN(x)) throw new M.UserError(`${what}: not a length (${v}).`);
  return x;
}

function upper(v, allowed, what) {
  if (v === undefined || v === null || v === "") return "";
  const s = String(v).toUpperCase().replace(/[\s-]+/g, "_");
  if (!allowed.includes(s)) throw new M.UserError(`${what}: one of ${allowed.join(", ")}.`);
  return s;
}

/** The point (inches) as world px, "x,y" text as the app's actions take. */
function px(project, x, y, what) {
  const k = M.pxPerInch(project);
  return { x: inches(x, `${what} x`) * k, y: inches(y, `${what} y`) * k };
}

/** The cans' layout choices, as the app's LightSpec. */
function lightSpec(a) {
  const spec = {};
  if (a.pattern !== undefined) spec.pattern = upper(a.pattern, PATTERNS, "pattern");
  if (a.count !== undefined) spec.count = Math.max(0, Math.round(a.count));
  if (a.rows !== undefined) spec.rows = Math.max(0, Math.round(a.rows));
  if (a.columns !== undefined) spec.cols = Math.max(0, Math.round(a.columns));
  if (a.spacing !== undefined) spec.spacingIn = inches(a.spacing, "spacing");
  if (a.per_switch !== undefined) spec.perSwitch = Math.max(0, Math.round(a.per_switch));
  if (a.fixture !== undefined) {
    const f = FIXTURES[String(a.fixture).toLowerCase().replace(/[^a-z0-9]/g, "")];
    if (!f) throw new M.UserError(`fixture: one of ${Object.keys(FIXTURES).join(", ")}.`);
    spec.fixture = f;
  }
  return spec;
}

/** The actions for the electrical tool: the whole floor, one room as it is, or one room with its card's choices set. */
function electricalActions(project, a) {
  const hasPoint = a.x !== undefined && a.y !== undefined;
  const choices = ["room_type", "light", "pattern", "count", "rows", "columns", "spacing", "per_switch", "three_way", "switch_door",
    "under_cabinet", "extra_plugs", "floor_plug", "tv_plug"].filter((k) => a[k] !== undefined);
  if (!hasPoint) {
    if (choices.length) throw new M.UserError("Room choices need the room: give x and y (inches) inside it.");
    return [{ action: "ElectricalToCode", args: {} }];
  }
  const p = px(project, a.x, a.y, "room");
  if (!choices.length) return [{ action: "ElectricalToCode", args: { x: p.x, y: p.y } }];
  const spec = lightSpec(a);
  const tri = (v) => (v === undefined || v === null ? -1 : v ? 1 : 0);
  const opts = {
    type: upper(a.room_type, ROOM_TYPES, "room_type"),
    light: upper(a.light, LIGHTS, "light"),
    pattern: spec.pattern || "",
    cans: spec.count || 0,
    rows: spec.rows || 0,
    cols: spec.cols || 0,
    spacingIn: spec.spacingIn || 0,
    perSwitch: spec.perSwitch || 0,
    threeWay: tri(a.three_way),
    switchDoor: a.switch_door === undefined ? -1 : Math.round(a.switch_door),
    underCab: tri(a.under_cabinet),
    extraPlugs: a.extra_plugs === undefined ? 0 : Math.max(0, Math.round(a.extra_plugs)),
    floorPlug: !!a.floor_plug,
    tvPlug: !!a.tv_plug,
  };
  return [{ action: "SetRoomElectrical", args: { x: p.x, y: p.y, opts } }];
}

/** The action for the Light layout tool: over the room at x, y, or the box from x, y to x2, y2. */
function lightLayoutActions(project, a) {
  const p = px(project, a.x, a.y, "point");
  const args = { x: p.x, y: p.y, spec: lightSpec(a) };
  if (a.x2 !== undefined || a.y2 !== undefined) {
    if (a.x2 === undefined || a.y2 === undefined) throw new M.UserError("An area needs both x2 and y2.");
    const q = px(project, a.x2, a.y2, "corner");
    args.x2 = q.x; args.y2 = q.y;
  }
  return [{ action: "LayOutLights", args }];
}

/**
 * The switch card (Dec 2): what switch [a.switch] runs. lights: exactly these (empty: none); add / remove: change what it
 * runs; three_way_with: pair it with that switch as 3-ways (one traveler wire), or unpair. A light it takes comes off
 * any other switch. A 3-way that only has a traveler stands for the switch it runs to.
 */
function switchLegActions(state, a) {
  const els = state.elements || [];
  const byId = new Map(els.map((e) => [e.id, e]));
  const isSwitch = (e) => !!e && /Switch|Dimmer/.test(e.symbolName || "");
  const sw = byId.get(a.switch);
  if (!isSwitch(sw)) throw new M.UserError(`No switch with id "${a.switch}" (read_drawing lists them with their switchLegs).`);
  const legs = state.switchLegs || [];
  const out = legs.filter((l) => l.switchId === sw.id);
  const driver = out.length === 1 && isSwitch(byId.get(out[0].deviceId)) ? out[0].deviceId : sw.id;
  const actions = [];
  const want = (ids, what) => {
    for (const id of ids) {
      const d = byId.get(id);
      if (!d || isSwitch(d)) throw new M.UserError(`${what}: "${id}" is not a light or fan.`);
    }
    return ids;
  };
  if (a.lights !== undefined || a.add !== undefined || a.remove !== undefined) {
    const now = legs.filter((l) => l.switchId === driver && !isSwitch(byId.get(l.deviceId))).map((l) => l.deviceId);
    let ids = a.lights !== undefined ? want(a.lights, "lights") : now;
    if (a.add) ids = ids.concat(want(a.add, "add").filter((id) => !ids.includes(id)));
    if (a.remove) ids = ids.filter((id) => !a.remove.includes(id));
    actions.push({ action: "SetSwitchLegs", args: { switchId: sw.id, deviceIds: ids } });
  }
  if (a.three_way_with !== undefined) {
    if (!isSwitch(byId.get(a.three_way_with)) || a.three_way_with === sw.id) throw new M.UserError("three_way_with: the id of another switch.");
    actions.push({ action: "ToggleSwitchLeg", args: { switchId: sw.id, deviceId: a.three_way_with } });
  }
  if (!actions.length) throw new M.UserError("Say what to change: lights, add, remove or three_way_with.");
  return actions;
}

module.exports = { electricalActions, lightLayoutActions, switchLegActions, lightSpec, PATTERNS, LIGHTS, ROOM_TYPES, FIXTURES };
