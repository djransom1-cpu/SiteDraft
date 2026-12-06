/**
 * HVAC tool (Dan, Dec 2): HVAC to code runs in the open app (HvacCode.kt), so this only turns the arguments into the
 * app's own actions (HvacToCode, SetHvacSettings).
 */
const M = require("./model");

/** The actions for the hvac tool: lay out the active floor, after setting the house's rules of thumb when given. */
function hvacActions(project, a) {
  const keys = ["sqft_per_ton", "cfm_per_sqft", "cfm_per_register"].filter((k) => a[k] !== undefined);
  if (!keys.length) return [{ action: "HvacToCode", args: {} }];
  const now = (project && project.hvac) || {};
  const num = (v, what, lo, hi) => {
    const x = Number(v);
    if (!Number.isFinite(x) || x < lo || x > hi) throw new M.UserError(`${what}: a number from ${lo} to ${hi}.`);
    return x;
  };
  const settings = {
    sqftPerTon: a.sqft_per_ton !== undefined ? num(a.sqft_per_ton, "sqft_per_ton", 200, 1000) : (now.sqftPerTon ?? 500),
    cfmPerSqft: a.cfm_per_sqft !== undefined ? num(a.cfm_per_sqft, "cfm_per_sqft", 0.3, 3) : (now.cfmPerSqft ?? 1),
    cfmPerRegister: a.cfm_per_register !== undefined ? num(a.cfm_per_register, "cfm_per_register", 40, 300) : (now.cfmPerRegister ?? 100),
  };
  return [{ action: "SetHvacSettings", args: { settings } }];
}

module.exports = { hvacActions };
