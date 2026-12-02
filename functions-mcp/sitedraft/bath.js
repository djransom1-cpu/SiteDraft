/**
 * Bath accessories (Dan, Dec 1; BathAccessories.kt in the app): towel bars, a towel ring, a robe hook and a toilet
 * paper holder, placed like any symbol, with their height to the middle (accHeightIn) when given.
 */
const M = require("./model");
const T = require("./tools");

const HEIGHTS = { bar: 48, ring: 50, hook: 70, paper: 26 };

/** The library name for a kind ("towel bar" + length, "towel ring", "robe hook", "paper holder"). */
function accessoryName(kind, length) {
  const k = String(kind || "").toLowerCase();
  if (k.includes("bar")) {
    const n = length === undefined ? 24 : Math.round(M.parseLength(length));
    if (![18, 24, 30, 36].includes(n)) throw new M.UserError("Towel bars come 18\", 24\", 30\" or 36\".");
    return `Towel Bar ${n}"`;
  }
  if (k.includes("ring")) return "Towel Ring";
  if (k.includes("hook") || k.includes("robe")) return "Robe Hook";
  if (k.includes("paper") || k.includes("tp") || k.includes("toilet")) return "Toilet Paper Holder";
  throw new M.UserError("kind: towel bar, towel ring, robe hook or paper holder.");
}

function placeBathAccessory(state, a) {
  const name = accessoryName(a.kind, a.length);
  const out = T.placeSymbol(state, { x: a.x, y: a.y, rotation: a.rotation, name });
  const sym = out.state.elements[out.state.elements.length - 1];
  if (a.height !== undefined) {
    const h = M.parseLength(a.height);
    if (h === null || Number.isNaN(h) || h <= 0) throw new M.UserError(`height: not a length (${a.height}).`);
    sym.properties = { ...sym.properties, accHeightIn: h };
  }
  const kind = name.startsWith("Towel Bar") ? "bar" : name === "Towel Ring" ? "ring" : name === "Robe Hook" ? "hook" : "paper";
  return { state: out.state, result: { ...out.result, heightToMiddle: `${sym.properties.accHeightIn ?? HEIGHTS[kind]}"` } };
}

module.exports = { accessoryName, placeBathAccessory, HEIGHTS };
